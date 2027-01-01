package app.floatingclawd

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The same "today" and merge rules as desktop/src/core/today.js and merge.js. Change both together.

@Serializable
data class Task(
    val id: String,
    val title: String,
    val done: Boolean = false,
    @SerialName("done_at") val doneAt: String? = null,
    @SerialName("for_date") val forDate: String,
    val position: Double = 0.0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    val deleted: Boolean = false,
)

data class TodayView(val open: List<Task>, val done: List<Task>) {
    val total get() = open.size + done.size
}

fun instantOf(iso: String): Instant = OffsetDateTime.parse(iso).toInstant()

/** Today's tasks plus unfinished ones from earlier days. Finished ones show only on the day they were finished. */
fun buildView(tasks: Collection<Task>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): TodayView {
    val live = tasks.filter { !it.deleted }
    val iso = today.toString()
    return TodayView(
        open = live.filter { !it.done && it.forDate <= iso }
            .sortedWith(compareBy<Task> { it.position }.thenBy { instantOf(it.createdAt) }),
        done = live.filter { t ->
            t.done && (t.forDate == iso || t.doneAt?.let { instantOf(it).atZone(zone).toLocalDate() } == today)
        }.sortedByDescending { t -> t.doneAt?.let(::instantOf) ?: Instant.EPOCH },
    )
}

/** Where a rolled-over task came from, or null when it belongs to today. */
fun rolloverTag(forDate: String, today: LocalDate): String? {
    val from = LocalDate.parse(forDate)
    val days = ChronoUnit.DAYS.between(from, today)
    return when {
        days <= 0 -> null
        days == 1L -> "YESTERDAY"
        days <= 6 -> from.dayOfWeek.short()
        else -> "${from.month.name.take(3)} ${from.dayOfMonth}"
    }
}

fun DayOfWeek.short() = name.take(3)
fun dateLabel(d: LocalDate) = "${d.dayOfWeek.short()} · ${d.month.name.take(3)} ${d.dayOfMonth}"

const val MAX_TITLE = 200

sealed interface Title {
    data class Ok(val text: String) : Title
    data class Bad(val why: String) : Title
}

fun checkTitle(raw: String): Title {
    val t = raw.trim()
    return when {
        t.isEmpty() -> Title.Bad("Type something first")
        t.codePointCount(0, t.length) > MAX_TITLE -> Title.Bad("Keep it under 200 characters") // counted like Postgres
        else -> Title.Ok(t)
    }
}

/** The 6 PM line: one thing to know, or null when there is nothing to say. */
fun reminderLine(open: List<Task>): String? = when (open.size) {
    0 -> null
    1 -> "1 left: ${open[0].title}"
    else -> "${open.size} tasks left today"
}

/** [pending] holds the rows the server has not confirmed yet. Last write wins on updated_at. */
@Serializable
data class Board(val rows: Map<String, Task> = emptyMap(), val pending: Map<String, Task> = emptyMap()) {
    fun edit(t: Task) = Board(rows + (t.id to t), pending + (t.id to t))

    fun mergeRemote(remote: Task): Board {
        val at = instantOf(remote.updatedAt)
        rows[remote.id]?.let { if (at < instantOf(it.updatedAt)) return this }
        val waiting = pending[remote.id]
        return Board(
            rows + (remote.id to remote),
            if (waiting != null && instantOf(waiting.updatedAt) <= at) pending - remote.id else pending,
        )
    }

    /** Forgets what the server accepted, except tasks edited again while the upload was running. */
    fun ack(sent: Collection<Task>) = copy(pending = pending - sent.filter { pending[it.id] == it }.map { it.id }.toSet())
}

enum class Mood { IDLE, COFFEE, SLEEPY, OFFLINE, CELEBRATE }

fun pickMood(view: TodayView, hour: Int, offline: Boolean, signedIn: Boolean): Mood = when {
    !signedIn -> Mood.SLEEPY
    offline -> Mood.OFFLINE
    view.total > 0 && view.open.isEmpty() -> Mood.CELEBRATE
    hour >= 23 || hour < 5 -> Mood.SLEEPY
    hour < 12 && view.done.isEmpty() && view.open.isNotEmpty() -> Mood.COFFEE
    else -> Mood.IDLE
}
