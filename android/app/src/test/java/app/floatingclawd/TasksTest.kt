package app.floatingclawd

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The same cases as desktop/test/today.test.js and merge.test.js, so both apps show the same list.
class TasksTest {
    private val today = LocalDate.parse("2026-11-24") // a Tuesday
    private val manila = ZoneId.of("Asia/Manila")
    private var n = 0

    private fun task(
        id: String = "t${++n}", title: String = "x", done: Boolean = false, doneAt: String? = null,
        forDate: String = "2026-11-24", position: Double = 1.0, updatedAt: String = "2026-11-24T08:00:00Z", deleted: Boolean = false,
    ) = Task(id, title, done, doneAt, forDate, position, "2026-11-24T08:00:00Z", updatedAt, deleted)

    private fun view(vararg t: Task) = buildView(t.toList(), today, manila)

    @Test fun `unfinished task from yesterday rolls over`() =
        assertEquals(1, view(task(forDate = "2026-11-23")).open.size)

    @Test fun `task for tomorrow stays hidden`() = assertEquals(0, view(task(forDate = "2026-11-25")).total)

    @Test fun `task finished yesterday is hidden`() =
        assertEquals(0, view(task(forDate = "2026-11-23", done = true, doneAt = "2026-11-23T10:00:00Z")).total)

    @Test fun `old task finished today counts as done today`() =
        assertEquals(1, view(task(forDate = "2026-11-22", done = true, doneAt = "2026-11-24T07:00:00Z")).done.size)

    @Test fun `done day uses local time, not UTC`() { // 17:00Z on the 23rd is 01:00 on the 24th in Manila
        assertEquals(1, view(task(forDate = "2026-11-22", done = true, doneAt = "2026-11-23T17:00:00Z")).done.size)
    }

    @Test fun `deleted tasks never show`() = assertEquals(0, view(task(deleted = true), task(deleted = true, done = true)).total)

    @Test fun `open sorts by position, done by newest first`() {
        val v = view(
            task("a", position = 2.0), task("b", position = 1.0),
            task("c", done = true, doneAt = "2026-11-24T01:00:00Z"), task("d", done = true, doneAt = "2026-11-24T03:00:00+00:00"),
        )
        assertEquals(listOf("b", "a"), v.open.map { it.id })
        assertEquals(listOf("d", "c"), v.done.map { it.id })
    }

    @Test fun `rollover tags match the laptop`() {
        assertNull(rolloverTag("2026-11-24", today))
        assertEquals("YESTERDAY", rolloverTag("2026-11-23", today))
        assertEquals("SAT", rolloverTag("2026-11-21", today))
        assertEquals("NOV 10", rolloverTag("2026-11-10", today))
    }

    @Test fun `titles are checked like the laptop`() {
        assertEquals(Title.Bad("Type something first"), checkTitle("   "))
        assertEquals(Title.Bad("Keep it under 200 characters"), checkTitle("a".repeat(201)))
        assertTrue(checkTitle("👋".repeat(200)) is Title.Ok) // an emoji counts once
        assertEquals(Title.Ok("hi 👋"), checkTitle("  hi 👋 "))
    }

    @Test fun `reminder says one thing or nothing`() {
        assertNull(reminderLine(emptyList()))
        assertEquals("1 left: Reply to group chat", reminderLine(listOf(task(title = "Reply to group chat"))))
        assertEquals("3 tasks left today", reminderLine(List(3) { task() }))
    }

    @Test fun `offline edit survives an older server copy`() {
        val b = Board().edit(task("a", done = true, updatedAt = "2026-11-24T10:05:00.000Z"))
            .mergeRemote(task("a", updatedAt = "2026-11-24T10:00:00+00:00"))
        assertTrue(b.rows.getValue("a").done)
        assertEquals(1, b.pending.size)
    }

    @Test fun `newer server copy wins and drops the waiting edit`() {
        val b = Board().edit(task("a", done = true, updatedAt = "2026-11-24T10:05:00.000Z"))
            .mergeRemote(task("a", title = "Laptop", updatedAt = "2026-11-24T10:10:00.123456+00:00"))
        assertEquals("Laptop", b.rows.getValue("a").title)
        assertTrue(b.pending.isEmpty())
    }

    @Test fun `server echo of the same instant clears the waiting edit`() {
        val b = Board().edit(task("a", updatedAt = "2026-11-24T10:05:00.123Z"))
            .mergeRemote(task("a", updatedAt = "2026-11-24T10:05:00.123+00:00"))
        assertTrue(b.pending.isEmpty())
    }

    @Test fun `edit made during an upload stays waiting`() {
        val v1 = task("a", title = "A", updatedAt = "2026-11-24T10:00:00Z")
        val v2 = v1.copy(title = "B", updatedAt = "2026-11-24T10:01:00Z")
        assertEquals(listOf(v2), Board().edit(v1).edit(v2).ack(listOf(v1)).pending.values.toList())
        assertTrue(Board().edit(v1).ack(listOf(v1)).pending.isEmpty())
    }

    @Test fun `mood follows the list`() {
        val open = TodayView(listOf(task()), emptyList())
        val allDone = TodayView(emptyList(), listOf(task(done = true)))
        assertEquals(Mood.OFFLINE, pickMood(allDone, 15, offline = true, signedIn = true))
        assertEquals(Mood.CELEBRATE, pickMood(allDone, 15, offline = false, signedIn = true))
        assertEquals(Mood.COFFEE, pickMood(open, 9, offline = false, signedIn = true))
        assertEquals(Mood.IDLE, pickMood(open, 15, offline = false, signedIn = true))
        assertEquals(Mood.SLEEPY, pickMood(open, 2, offline = false, signedIn = true))
    }
}
