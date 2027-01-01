package app.floatingclawd

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The real requests over a real socket, against android/dev/fake-supabase.mjs. Skipped when Node isn't installed. */
class ServerTest {
    private var server: Process? = null
    private val port = 8790
    private val base = "http://127.0.0.1:$port"

    private fun phone() = Repo(SupabaseApi(base, "test"), MemoryDisk())
    private fun Repo.open() = state.value.view(LocalDate.now()).open

    @Before fun start() {
        val script = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "dev/fake-supabase.mjs") }.first { it.exists() }
        server = try { ProcessBuilder("node", script.path, "$port").redirectErrorStream(true).start() } catch (e: java.io.IOException) { null }
        assumeTrue("Node is not installed", server != null)
        server!!.inputStream.bufferedReader().readLine() // "fake Supabase on …"
    }
    @After fun stop() { server?.destroy(); server?.waitFor(5, TimeUnit.SECONDS) }

    private fun post(path: String, body: String) = (URL(base + path).openConnection() as HttpURLConnection).run {
        requestMethod = "POST"; doOutput = true; outputStream.use { it.write(body.toByteArray()) }; responseCode
    }

    @Test fun `phone and laptop end up with the same list`() = runBlocking {
        val phone = phone()
        assertEquals(400, (runCatching { phone.signIn("ana@example.com", "nope") }.exceptionOrNull() as ApiError.Refused).status)
        phone.signIn("ana@example.com", "clawd-test")
        assertEquals(SyncResult.OK, phone.sync())
        assertEquals(listOf("Finish thesis chapter 3", "Reply to group chat", "Book the dentist and ask about Saturday"), phone.open().map { it.title })

        phone.setDone(phone.open()[0].id, true)
        phone.add("Typed on the phone ✓ \"quotes\"")
        assertEquals(SyncResult.OK, phone.sync())
        assertEquals(0, phone.state.value.waiting)

        val other = phone().apply { signIn("ana@example.com", "clawd-test"); sync() }
        assertEquals(listOf("Reply to group chat", "Book the dentist and ask about Saturday", "Typed on the phone ✓ \"quotes\""), other.open().map { it.title })

        Thread.sleep(5)
        post("/_laptop", """{"id":"${phone.open()[0].id}","title":"Changed on the laptop"}""")
        phone.sync()
        assertEquals("Changed on the laptop", phone.open()[0].title)
    }

    @Test fun `people only see their own list, and an ended session signs out`() = runBlocking {
        val ben = phone().apply { signIn("ben@example.com", "clawd-test"); sync() }
        assertEquals(listOf("Ben's only task"), ben.open().map { it.title })
        post("/_end", "{}")
        assertEquals(SyncResult.SIGNED_OUT, ben.sync())
        assertTrue(ben.open().isEmpty())
    }

    @Test fun `a server that is gone means offline, not signed out`() = runBlocking {
        val phone = phone().apply { signIn("ana@example.com", "clawd-test"); sync() }
        stop()
        phone.add("Offline task")
        assertEquals(SyncResult.OFFLINE, phone.sync())
        assertTrue(phone.state.value.signedIn)
        assertEquals(1, phone.state.value.waiting)
    }
}
