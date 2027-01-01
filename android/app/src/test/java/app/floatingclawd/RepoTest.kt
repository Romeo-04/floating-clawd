package app.floatingclawd

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoTest {
    private var clock = Instant.parse("2026-11-24T09:00:00Z")

    /** A tiny server with the same last-write-wins rule as the database trigger. */
    private inner class FakeApi : Api {
        val rows = mutableMapOf<String, Task>()
        var down = false
        var sessionOver = false
        var goodToken = "access-1"
        var refreshes = 0
        var pushes = 0
        var duringPush: () -> Unit = {}

        private fun check(s: Session) {
            if (down) throw ApiError.Offline("no network")
            if (s.access != goodToken) throw ApiError.Refused(401, "JWT expired")
        }
        override suspend fun signIn(email: String, password: String): Session {
            if (down) throw ApiError.Offline("no network")
            if (password != "right") throw ApiError.Refused(400, "Invalid login credentials")
            return session(email.substringBefore("@"))
        }
        override suspend fun refresh(session: Session): Session {
            if (down) throw ApiError.Offline("no network")
            if (sessionOver) throw ApiError.Refused(400, "Invalid Refresh Token")
            refreshes++
            goodToken = "access-${refreshes + 1}"
            return session.copy(access = goodToken, refresh = "refresh-${refreshes + 1}", expiresAt = clock.epochSecond + 3600)
        }
        override suspend fun signOut(session: Session) = check(session)
        override suspend fun pull(session: Session, since: Instant, sinceDate: LocalDate): List<Task> { check(session); return rows.values.toList() }
        override suspend fun push(session: Session, tasks: List<Task>) {
            check(session)
            pushes++
            duringPush().also { duringPush = {} }
            for (t in tasks) if (rows[t.id]?.let { instantOf(t.updatedAt) < instantOf(it.updatedAt) } != true) rows[t.id] = t
        }
    }

    private fun session(user: String = "ana") = Session("access-1", "refresh-1", clock.epochSecond + 3600, user, "$user@example.com")
    private val api = FakeApi()
    private val disk = MemoryDisk(Saved(owner = "ana"), session())
    private fun repo() = Repo(api, disk, { clock }, { ZoneOffset.UTC })
    private fun Repo.open() = state.value.view(today(), ZoneOffset.UTC).open
    private fun Repo.done() = state.value.view(today(), ZoneOffset.UTC).done

    private fun remote(id: String, title: String = id, at: String = "2026-11-24T08:00:00Z") =
        Task(id, title, false, null, "2026-11-24", 1.0, at, at).also { api.rows[id] = it }

    @Test fun `a tick made offline survives a restart and is sent later`() = runBlocking {
        remote("a")
        val r = repo()
        assertEquals(SyncResult.OK, r.sync())
        api.down = true
        r.setDone("a", true)
        assertEquals(SyncResult.OFFLINE, r.sync())
        assertTrue(r.state.value.saved.offline)
        assertFalse(api.rows.getValue("a").done)

        api.down = false
        val restarted = repo()
        assertEquals(listOf("a"), restarted.done().map { it.id })
        assertEquals(SyncResult.OK, restarted.sync())
        assertTrue(api.rows.getValue("a").done)
        assertEquals(0, restarted.state.value.waiting)
        assertFalse(restarted.state.value.saved.offline)
    }

    @Test fun `the same tick arriving twice changes nothing the second time`() = runBlocking {
        remote("a")
        val r = repo().apply { sync() }
        r.setDone("a", true)
        val first = disk.saved
        clock = clock.plusSeconds(5)
        r.setDone("a", true)
        assertEquals(first, disk.saved)
    }

    @Test fun `a tick counts even when the phone clock is behind the laptop`() = runBlocking {
        remote("a", at = "2026-11-24T09:03:00.123456Z") // three minutes ahead of this phone
        val r = repo().apply { sync() }
        r.setDone("a", true)
        r.sync()
        assertTrue(api.rows.getValue("a").done)
        assertEquals(1, r.done().size)
    }

    @Test fun `an edit made during an upload is sent too`() = runBlocking {
        remote("a")
        val r = repo().apply { sync() }
        r.rename("a", "First")
        api.duringPush = { clock = clock.plusSeconds(1); r.rename("a", "Second") }
        r.sync()
        assertEquals("Second", api.rows.getValue("a").title)
        assertEquals(2, api.pushes)
        assertEquals(0, r.state.value.waiting)
    }

    @Test fun `an expired token is renewed once and the sync goes through`() = runBlocking {
        remote("a")
        api.goodToken = "something else"
        val r = repo()
        assertEquals(SyncResult.OK, r.sync())
        assertEquals(1, api.refreshes)
        assertEquals("refresh-2", disk.session?.refresh)
        assertEquals(1, r.open().size)
    }

    @Test fun `no connection while renewing keeps the person signed in`() = runBlocking {
        disk.session = session().copy(expiresAt = 0)
        api.down = true
        val r = repo()
        assertEquals(SyncResult.OFFLINE, r.sync())
        assertTrue(r.state.value.signedIn)
    }

    @Test fun `a session that ended shows signed out and keeps unsent edits for the same person only`() = runBlocking {
        val r = repo()
        r.add("Water the plants")
        disk.session = disk.session!!.copy(expiresAt = 0)
        api.sessionOver = true
        val r2 = repo()
        assertEquals(SyncResult.SIGNED_OUT, r2.sync())
        assertNull(disk.session)
        assertEquals(0, r2.open().size) // not shown while signed out

        r2.signIn("ana@example.com", "right")
        assertEquals(listOf("Water the plants"), r2.open().map { it.title })
    }

    @Test fun `someone else signing in never sees or sends the last person's tasks`() = runBlocking {
        repo().add("Ana's task")
        disk.session = null
        val r = repo()
        r.signIn("ben@example.com", "right")
        assertEquals(0, r.open().size)
        assertEquals(0, r.state.value.waiting)
        assertEquals("ben", disk.saved.owner)
    }

    @Test fun `signing out works offline and clears the phone but keeps settings`() = runBlocking {
        val r = repo()
        r.add("Private")
        r.setSettings { it.copy(remindAt = 20 * 60) }
        api.down = true
        r.signOut()
        assertNull(disk.session)
        assertEquals(Saved(settings = Settings(remindAt = 20 * 60)), disk.saved)
    }

    @Test fun `signing out during a sync is not undone by the answer`() = runBlocking {
        val r = repo()
        r.add("Private")
        api.duringPush = { runBlocking { r.signOut() } }
        assertEquals(SyncResult.SIGNED_OUT, r.sync())
        assertEquals(Board(), disk.saved.board)
        assertNull(disk.saved.owner)
    }

    @Test fun `a wrong password explains itself`() = runBlocking {
        disk.session = null
        val r = repo()
        val e = runCatching { r.signIn("ana@example.com", "wrong") }.exceptionOrNull()
        assertEquals("Invalid login credentials", e?.message)
        assertFalse(r.state.value.signedIn)
    }

    @Test fun `new tasks go to the end and can be moved`() {
        val r = repo()
        listOf("one", "two", "three").forEach { r.add(it) }
        assertEquals(listOf("one", "two", "three"), r.open().map { it.title })
        r.move(r.open()[2].id, -1)
        assertEquals(listOf("one", "three", "two"), r.open().map { it.title })
        r.move(r.open()[0].id, -1) // already first
        assertEquals(listOf("one", "three", "two"), r.open().map { it.title })
    }

    @Test fun `a deleted task can be brought back`() {
        val r = repo()
        r.add("Oops")
        val id = r.open()[0].id
        r.setDeleted(id, true)
        assertEquals(0, r.open().size)
        r.setDeleted(id, false)
        assertEquals(1, r.open().size)
    }

    @Test fun `old finished tasks are dropped from the phone`() = runBlocking {
        remote("old", at = "2026-10-01T08:00:00Z").also {
            api.rows["old"] = it.copy(done = true, doneAt = it.updatedAt, forDate = "2026-10-01")
        }
        remote("old-open", at = "2026-10-01T08:00:00Z").also { api.rows["old-open"] = it.copy(forDate = "2026-10-01") }
        val r = repo().apply { sync() }
        assertEquals(setOf("old-open"), r.state.value.saved.board.rows.keys)
    }

    @Test fun `only one reminder a day, and a new time starts over`() {
        val r = repo()
        val day = LocalDate.parse("2026-11-24")
        assertTrue(r.claimReminder(day))
        assertFalse(r.claimReminder(day)) // the second of the two alarms
        r.setReminder(true, 20 * 60)
        assertTrue(r.claimReminder(day))
        assertTrue(r.claimReminder(day.plusDays(1)))
    }

    @Test fun `reminder time is today if still ahead, otherwise tomorrow`() {
        val now = Instant.parse("2026-11-24T17:00:00Z").atZone(ZoneOffset.UTC)
        assertEquals("2026-11-24T18:00Z", Alarms.nextReminder(now, 18 * 60, today = true).toString())
        assertEquals("2026-11-25T18:00Z", Alarms.nextReminder(now, 18 * 60, today = false).toString())
        assertEquals("2026-11-25T17:00Z", Alarms.nextReminder(now, 17 * 60, today = true).toString())
    }
}
