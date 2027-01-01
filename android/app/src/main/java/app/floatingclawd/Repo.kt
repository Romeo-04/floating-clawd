package app.floatingclawd

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
data class Settings(
    val skin: Skin = Skin.PINK,
    val remind: Boolean = true,
    val remindAt: Int = 18 * 60, // minutes after midnight
    val askedToNotify: Boolean = false,
)

/** What is written to the phone. [owner] says whose tasks these are, so nobody else ever sees them. */
@Serializable
data class Saved(
    val owner: String? = null,
    val board: Board = Board(),
    val offline: Boolean = false,
    val syncedAt: Long? = null,
    val remindedOn: String? = null,
    val settings: Settings = Settings(),
)

interface Disk {
    fun readSaved(): Saved
    fun writeSaved(s: Saved)
    fun readSession(): Session?
    fun writeSession(s: Session?)
}

data class State(val session: Session?, val saved: Saved, val syncing: Boolean = false) {
    val signedIn get() = session != null
    val settings get() = saved.settings
    val waiting get() = saved.board.pending.size
    fun view(today: LocalDate, zone: ZoneId = ZoneId.systemDefault()) =
        if (signedIn) buildView(saved.board.rows.values, today, zone) else TodayView(emptyList(), emptyList())
}

enum class SyncResult { OK, OFFLINE, SIGNED_OUT }

/**
 * The one owner of the list on the phone. The app, the widget, the reminder and the background sync all
 * go through it, and all run in one process. Every edit is on disk before anything is sent.
 */
class Repo(
    private val api: Api,
    private val disk: Disk,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val lock = Any()
    private val network = Mutex() // one sync at a time, so a refresh token is never used twice
    private val _state = MutableStateFlow(load())
    val state: StateFlow<State> = _state

    private fun load(): State {
        val session = disk.readSession()
        val saved = disk.readSaved()
        return State(session, if (session != null && session.userId != saved.owner) saved.copy(owner = session.userId, board = Board()) else saved)
    }

    fun today(): LocalDate = now().atZone(zone()).toLocalDate()

    private fun save(change: (Saved) -> Saved) = synchronized(lock) {
        val next = change(_state.value.saved)
        if (next != _state.value.saved) { disk.writeSaved(next); _state.value = _state.value.copy(saved = next) }
    }

    fun setSettings(change: (Settings) -> Settings) = save { it.copy(settings = change(it.settings)) }

    /** A new time counts from now on, even if today's reminder was already shown. */
    fun setReminder(on: Boolean, at: Int) = save { it.copy(remindedOn = null, settings = it.settings.copy(remind = on, remindAt = at)) }

    /** True for the first caller on [day] only. */
    fun claimReminder(day: LocalDate): Boolean = synchronized(lock) {
        (_state.value.saved.remindedOn != day.toString()).also { if (it) save { s -> s.copy(remindedOn = day.toString()) } }
    }
    fun setOffline(offline: Boolean) = save { it.copy(offline = offline) }

    // ---- edits ----

    /** Returns false when there is no such task or nobody is signed in. */
    private fun edit(id: String, change: (Task) -> Task): Boolean = synchronized(lock) {
        val s = _state.value
        val row = s.saved.board.rows[id]
        if (!s.signedIn || row == null) return false
        val next = change(row)
        if (next != row) save { it.copy(board = it.board.edit(next.copy(updatedAt = stampAfter(row).toString()))) }
        true
    }

    /** Later than the copy being edited even if this phone's clock runs behind, or the edit would lose to it. */
    private fun stampAfter(row: Task): Instant =
        maxOf(stamp(), instantOf(row.updatedAt).truncatedTo(ChronoUnit.MILLIS).plusMillis(1))

    private fun stamp() = now().truncatedTo(ChronoUnit.MILLIS)

    fun add(raw: String): Title {
        val t = checkTitle(raw)
        if (t is Title.Ok) synchronized(lock) {
            if (!_state.value.signedIn) return Title.Bad("Sign in first")
            val at = stamp().toString()
            val last = _state.value.view(today(), zone()).open.maxOfOrNull { it.position } ?: 0.0
            val task = Task(UUID.randomUUID().toString(), t.text, false, null, today().toString(), maxOf(last, 0.0) + 1, at, at)
            save { it.copy(board = it.board.edit(task)) }
        }
        return t
    }

    /** Takes the wanted result, not "flip", so a tap that arrives twice does no harm. */
    fun setDone(id: String, done: Boolean) = edit(id) {
        if (it.done == done) it else it.copy(done = done, doneAt = if (done) stamp().toString() else null)
    }

    fun rename(id: String, raw: String): Title {
        val t = checkTitle(raw)
        if (t is Title.Ok) edit(id) { it.copy(title = t.text) }
        return t
    }

    fun setDeleted(id: String, deleted: Boolean) = edit(id) { it.copy(deleted = deleted) }

    /** Moves an open task one place up (-1) or down (+1). */
    fun move(id: String, by: Int) = synchronized(lock) {
        val order = _state.value.view(today(), zone()).open.map { it.id }.toMutableList()
        val from = order.indexOf(id)
        val to = from + by
        if (from >= 0 && to in order.indices) {
            order.add(to, order.removeAt(from))
            order.forEachIndexed { i, other -> edit(other) { it.copy(position = i + 1.0) } }
        }
    }

    // ---- account ----

    suspend fun signIn(email: String, password: String) = network.withLock {
        val s = api.signIn(email.trim(), password)
        synchronized(lock) {
            disk.writeSession(s)
            // Same person again: keep what was still waiting to be sent. Someone else: start empty.
            val saved = _state.value.saved.let { if (it.owner == s.userId) it else it.copy(owner = s.userId, board = Board(), syncedAt = null) }
            disk.writeSaved(saved)
            _state.value = State(s, saved)
        }
    }

    /** Clears this phone first, so it works offline. Telling the server is best effort. */
    suspend fun signOut() {
        val old = synchronized(lock) {
            val session = _state.value.session
            val saved = Saved(settings = _state.value.settings)
            disk.writeSaved(saved)
            disk.writeSession(null)
            _state.value = State(null, saved)
            session
        } ?: return
        try { api.signOut(old) } catch (e: ApiError) { /* the token simply expires */ }
    }

    // ---- sync ----

    suspend fun sync(): SyncResult = network.withLock {
        val start = _state.value.session ?: return SyncResult.SIGNED_OUT
        synchronized(lock) { _state.value = _state.value.copy(syncing = true) }
        try {
            withSession(start) { s ->
                val since = now().minus(HISTORY)
                val sinceDate = since.atZone(zone()).toLocalDate()
                val remote = api.pull(s, since.truncatedTo(ChronoUnit.MILLIS), sinceDate)
                saveFor(s) { saved ->
                    val merged = remote.fold(saved.board, Board::mergeRemote)
                    saved.copy(board = merged.copy(rows = merged.rows.filter { (id, t) ->
                        id in merged.pending || (!t.done && !t.deleted) || t.forDate >= sinceDate.toString() || instantOf(t.updatedAt) >= since
                    }))
                }
                // Loop: an edit made during an upload goes out right after it.
                while (true) {
                    val rows = _state.value.takeIf { it.session?.userId == s.userId }?.saved?.board?.pending?.values?.toList().orEmpty()
                    if (rows.isEmpty()) break
                    api.push(s, rows)
                    saveFor(s) { it.copy(board = it.board.ack(rows)) }
                }
                saveFor(s) { it.copy(offline = false, syncedAt = now().toEpochMilli()) }
            }
            if (_state.value.signedIn) SyncResult.OK else SyncResult.SIGNED_OUT
        } catch (e: ApiError) {
            if (!_state.value.signedIn) SyncResult.SIGNED_OUT else { setOffline(true); SyncResult.OFFLINE }
        } finally {
            synchronized(lock) { _state.value = _state.value.copy(syncing = false) }
        }
    }

    /** Runs [work] with a fresh token, and once more with a new one if the server says it has expired. */
    private suspend fun withSession(start: Session, work: suspend (Session) -> Unit) {
        val s = if (start.expiresAt - now().epochSecond < 60) renew(start) else start
        try { work(s) } catch (e: ApiError.Refused) { if (e.status == 401) work(renew(s)) else throw e }
    }

    private suspend fun renew(old: Session): Session {
        val fresh = try { api.refresh(old) } catch (e: ApiError.Refused) {
            // The session is over. Keep the tasks on disk with their owner's name: unsent edits go out if they
            // sign back in, and signing in as anyone else clears them.
            synchronized(lock) { if (_state.value.session == old) { disk.writeSession(null); _state.value = _state.value.copy(session = null) } }
            throw e
        }
        synchronized(lock) {
            if (_state.value.session != old) throw ApiError.Offline("Signed out meanwhile")
            disk.writeSession(fresh)
            _state.value = _state.value.copy(session = fresh)
        }
        return fresh
    }

    /** Drops an answer that arrives after the person signed out or someone else signed in. */
    private fun saveFor(s: Session, change: (Saved) -> Saved) = synchronized(lock) {
        if (_state.value.session?.userId == s.userId) save(change)
    }

    private companion object { val HISTORY: Duration = Duration.ofDays(14) }
}
