package app.floatingclawd

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Serializable
data class Session(val access: String, val refresh: String, val expiresAt: Long, val userId: String, val email: String)

sealed class ApiError(message: String) : Exception(message) {
    /** No answer, or the server is having trouble. Worth trying again later. */
    class Offline(why: String) : ApiError(why)
    /** The server answered and said no. */
    class Refused(val status: Int, why: String) : ApiError(why)
}

interface Api {
    suspend fun signIn(email: String, password: String): Session
    suspend fun refresh(session: Session): Session
    suspend fun signOut(session: Session)
    suspend fun pull(session: Session, since: Instant, sinceDate: LocalDate): List<Task>
    suspend fun push(session: Session, tasks: List<Task>)
}

/** Supabase over plain HTTPS: five calls, so no client library. */
class SupabaseApi(private val base: String, private val anonKey: String, private val now: () -> Instant = Instant::now) : Api {
    @Serializable private data class User(val id: String, val email: String? = null)
    @Serializable private data class Token(
        @SerialName("access_token") val access: String,
        @SerialName("refresh_token") val refresh: String,
        @SerialName("expires_in") val expiresIn: Long,
        val user: User,
    )

    override suspend fun signIn(email: String, password: String) =
        token("password", buildJsonObject { put("email", email); put("password", password) })

    override suspend fun refresh(session: Session) =
        token("refresh_token", buildJsonObject { put("refresh_token", session.refresh) })

    private suspend fun token(grant: String, body: JsonObject): Session {
        val t = parse<Token>(call("POST", "/auth/v1/token?grant_type=$grant", null, body.toString()))
        return Session(t.access, t.refresh, now().epochSecond + t.expiresIn, t.user.id, t.user.email.orEmpty())
    }

    /** This phone only; the laptop stays signed in. */
    override suspend fun signOut(session: Session) { call("POST", "/auth/v1/logout?scope=local", session, "{}") }

    /** Everything open, plus anything from or changed since [since]. The same question the laptop asks. */
    override suspend fun pull(session: Session, since: Instant, sinceDate: LocalDate): List<Task> {
        val filter = URLEncoder.encode("(done.eq.false,for_date.gte.$sinceDate,updated_at.gte.$since)", "UTF-8")
        return parse(call("GET", "/rest/v1/tasks?select=*&or=$filter", session, null))
    }

    override suspend fun push(session: Session, tasks: List<Task>) {
        call("POST", "/rest/v1/tasks?on_conflict=id", session, JSON.encodeToString(tasks), "resolution=merge-duplicates,return=minimal")
    }

    private inline fun <reified T> parse(text: String): T = try {
        JSON.decodeFromString<T>(text)
    } catch (e: IllegalArgumentException) { // e.g. a hotel Wi-Fi sign-in page instead of the server
        throw ApiError.Offline("The server sent something unexpected")
    }

    private suspend fun call(method: String, path: String, session: Session?, body: String?, prefer: String? = null): String =
        withContext(Dispatchers.IO) {
            try {
                val c = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
                try {
                    c.requestMethod = method
                    c.connectTimeout = 10_000
                    c.readTimeout = 15_000
                    c.instanceFollowRedirects = false
                    c.setRequestProperty("apikey", anonKey)
                    c.setRequestProperty("Accept", "application/json")
                    session?.let { c.setRequestProperty("Authorization", "Bearer ${it.access}") }
                    prefer?.let { c.setRequestProperty("Prefer", it) }
                    if (body != null) {
                        c.doOutput = true
                        c.setRequestProperty("Content-Type", "application/json")
                        c.outputStream.use { it.write(body.toByteArray()) }
                    }
                    val status = c.responseCode
                    val text = (if (status < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    when (status) {
                        in 200..299 -> text
                        408, 429 -> throw ApiError.Offline("The server is busy")
                        in 400..499 -> throw ApiError.Refused(status, reason(text))
                        else -> throw ApiError.Offline("The server answered $status")
                    }
                } finally { c.disconnect() }
            } catch (e: IOException) {
                throw ApiError.Offline(e.message ?: "No connection")
            }
        }

    private fun reason(text: String): String {
        val o = try { JSON.parseToJsonElement(text) as? JsonObject } catch (e: IllegalArgumentException) { null }
        return listOf("msg", "message", "error_description").firstNotNullOfOrNull { (o?.get(it) as? JsonPrimitive)?.contentOrNull }
            ?: "The server said no"
    }
}
