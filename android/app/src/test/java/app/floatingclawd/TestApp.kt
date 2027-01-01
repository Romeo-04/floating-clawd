package app.floatingclawd

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.inspector.WindowInspector
import androidx.work.Configuration
import java.io.File
import java.time.Instant
import java.time.LocalDate
import org.robolectric.Shadows.shadowOf

/** The real app with a made-up list, no network and no keystore (Robolectric has none). */
class TestApp : App(), Configuration.Provider {
    // A real phone starts WorkManager from the manifest; Robolectric does not.
    override val workManagerConfiguration get() = Configuration.Builder().build()
    var down = false
    val disk = MemoryDisk()
    private val api = object : Api {
        override suspend fun signIn(email: String, password: String): Session {
            if (down) throw ApiError.Offline("no network")
            if (password != "clawd-test") throw ApiError.Refused(400, "Invalid login credentials")
            return ANA
        }
        override suspend fun refresh(session: Session) = session
        override suspend fun signOut(session: Session) {}
        override suspend fun pull(session: Session, since: Instant, sinceDate: LocalDate): List<Task> =
            if (down) throw ApiError.Offline("no network") else emptyList()
        override suspend fun push(session: Session, tasks: List<Task>) { if (down) throw ApiError.Offline("no network") }
    }
    override var repo = Repo(api, disk)
        private set

    /** As if the app had just started with this on the phone. */
    fun start(saved: Saved, session: Session? = ANA) {
        disk.saved = saved
        disk.session = session
        repo = Repo(api, disk)
    }
}

/**
 * Hands a broadcast to the class it names, as Android does. Robolectric only matches declared actions, so it
 * drops broadcasts sent to a class by name: our alarms and every tap on the widget.
 */
fun TestApp.deliver(intent: Intent) {
    val receiver = Class.forName(intent.component!!.className).getDeclaredConstructor().newInstance() as BroadcastReceiver
    val action = intent.action ?: "test.BY_NAME"
    registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
    sendBroadcast(Intent(intent).setComponent(null).setDataAndType(null, null).setAction(action))
    shadowOf(Looper.getMainLooper()).idle()
    unregisterReceiver(receiver)
}

/** Runs the main thread until [ready], or gives up after [seconds] and lets the test's own check explain. */
fun waitFor(seconds: Int = 20, ready: () -> Boolean) {
    val end = System.nanoTime() + seconds * 1_000_000_000L
    while (!ready() && System.nanoTime() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
}

val ANA = Session("a", "r", Long.MAX_VALUE / 2, "ana", "ana@example.com")

/** The same made-up day as the design mock. */
fun sampleDay(today: LocalDate = LocalDate.now()): List<Task> {
    val at = Instant.now()
    fun t(n: Int, title: String, daysAgo: Long = 0, doneMinutesAgo: Long? = null) = Task(
        "t$n", title, doneMinutesAgo != null, doneMinutesAgo?.let { at.minusSeconds(it).toString() },
        today.minusDays(daysAgo).toString(), n.toDouble(), at.minusSeconds(900).toString(), at.minusSeconds(900).toString(),
    )
    return listOf(
        t(1, "Finish thesis chapter 3", daysAgo = 4), t(2, "Reply to group chat"), t(3, "Book the dentist and ask about Saturday"),
        t(4, "Morning run", doneMinutesAgo = 10), t(5, "Submit lab report", doneMinutesAgo = 20),
    )
}

fun saved(tasks: List<Task>, pending: Int = 0, settings: Settings = Settings(askedToNotify = true), offline: Boolean = false) =
    Saved("ana", Board(tasks.associateBy { it.id }, tasks.take(pending).associateBy { it.id }), offline, settings = settings)

/** The top window: the screen itself, or the dialog, menu or sheet over it. */
fun shotOfTop(name: String) = shot(name, WindowInspector.getGlobalWindowViews().last())

fun shot(name: String, view: View) {
    val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(bmp))
    shot(name, bmp)
}

fun shot(name: String, bmp: Bitmap) {
    val dir = File(System.getProperty("shots")!!).apply { mkdirs() }
    File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

class MemoryDisk(var saved: Saved = Saved(), var session: Session? = null) : Disk {
    override fun readSaved() = saved
    override fun writeSaved(s: Saved) { saved = s }
    override fun readSession() = session
    override fun writeSession(s: Session?) { session = s }
}
