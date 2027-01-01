package app.floatingclawd

import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import java.lang.reflect.Proxy
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Draws the widget the way a home screen does: as RemoteViews put into another app's window. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h740dp-xxhdpi")
class WidgetTest {
    private val today = LocalDate.now()

    private fun draw(name: String, saved: Saved, session: Session? = ANA, size: DpSize = DpSize(328.dp, 432.dp), hour: Int = 15): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val views = runBlocking { GlanceRemoteViews().compose(activity, size) { WidgetBody(State(session, saved), today, hour) } }.remoteViews
        val d = activity.resources.displayMetrics.density
        val w = (size.width.value * d).toInt()
        val h = (size.height.value * d).toInt()
        val frame = AppWidgetHostView(activity).apply { // lists only fill inside a real widget host
            setPadding(0, 0, 0, 0)
            setBackgroundColor(Color.rgb(124, 92, 160))
        }
        activity.setContentView(frame, ViewGroup.LayoutParams(w, h))
        frame.addView(apply(views, activity, frame), FrameLayout.LayoutParams(w, h))
        shadowOf(Looper.getMainLooper()).idle()
        frame.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, w, h)
        shot("widget-$name", frame)
        return frame
    }

    private val taps = mutableListOf<Intent>()

    /** What a home screen does: draws the widget and hears each tap. Robolectric's own version loses which row it was. */
    private fun apply(views: RemoteViews, activity: Activity, frame: ViewGroup): View {
        val type = Class.forName("android.widget.RemoteViews\$InteractionHandler")
        val handler = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, _, args -> // (view, pendingIntent, response)
            val options = args[2].javaClass.getMethod("getLaunchOptions", View::class.java).invoke(args[2], args[0]) as android.util.Pair<*, *>
            taps.add(options.first as Intent)
        }
        return RemoteViews::class.java.getMethod("apply", Context::class.java, ViewGroup::class.java, type).invoke(views, activity, frame, handler) as View
    }

    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun View.words() = all(this).filter { it.isShown }.flatMap { listOfNotNull((it as? TextView)?.text?.toString(), it.contentDescription?.toString()) }

    @Test fun `a normal day shows open tasks, the count and the add bar`() {
        val words = draw("normal", saved(sampleDay())).words()
        assertTrue(words.toString(), words.containsAll(listOf("Today", dateLabel(today), "2/5", "Reply to group chat", "DONE · 2", "Morning run", "What's next?", "Refresh")))
    }

    @Test fun `offline says how many edits wait`() {
        val words = draw("offline", saved(sampleDay(), pending = 2, offline = true)).words()
        assertTrue(words.toString(), "OFFLINE · 2 WAITING" in words)
    }

    @Test fun `all done celebrates`() {
        val tasks = sampleDay(today).map { it.copy(done = true, doneAt = it.doneAt ?: it.updatedAt) }
        assertTrue("ALL DONE FOR TODAY" in draw("done", saved(tasks)).words())
    }

    @Test fun `an empty day asks for a first task`() = assertTrue("Nothing yet. What's first?" in draw("empty", saved(emptyList())).words())

    @Test fun `signed out never shows the cached tasks`() {
        val words = draw("signed-out", saved(sampleDay()), session = null).words()
        assertTrue("Sign in to see your list" in words)
        assertFalse(words.any { "group chat" in it })
    }

    @Test fun `a short widget drops the ledge but keeps add and the list`() {
        val words = draw("short", saved(sampleDay()), size = DpSize(328.dp, 200.dp)).words()
        assertTrue(words.toString(), "Add a task" in words && "Reply to group chat" in words)
    }

    @Test fun `narrow, orange and a long busy list still fit`() {
        draw("narrow", saved(sampleDay(), settings = Settings(skin = Skin.ORANGE)), size = DpSize(200.dp, 300.dp))
        val many = List(30) { Task("m$it", "Task number ${it + 1} with a name long enough to need a second line and then some more", it < 12, null, today.toString(), it.toDouble(), "2026-11-24T08:00:00Z", "2026-11-24T08:00:00Z") }
        draw("many", saved(many, settings = Settings(skin = Skin.ORANGE)))
    }

    @Test fun `everything you can tap is at least 48 dp tall`() {
        val root = draw("normal", saved(sampleDay()))
        val d = root.resources.displayMetrics.density
        val small = all(root).filter { it.isShown && it.isClickable && it.height > 0 && it.height < 48 * d - 1 }
        assertEquals(emptyList<String>(), small.map { "${it.contentDescription ?: it.javaClass.simpleName} ${it.height / d}" })
    }

    @Test fun `tapping a row ticks that task and keeps it for sending`() {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        app.start(saved(sampleDay()))
        app.down = true
        val root = draw("tap", app.disk.saved)
        val row = all(root).first { it.contentDescription?.startsWith("Reply to group chat") == true }
        var tappable: View? = row
        while (tappable != null && !tappable.isClickable) tappable = tappable.parent as? View
        tappable!!.performClick()
        // Rows in a list go through Glance's invisible activity, which passes this broadcast on.
        val extras = taps.single().extras!!
        @Suppress("DEPRECATION")
        app.deliver(extras.keySet().firstNotNullOf { extras.get(it) as? Intent })
        waitFor { app.repo.state.value.waiting > 0 }
        val task = app.repo.state.value.saved.board.rows.getValue("t2")
        assertTrue("ticked", task.done)
        assertEquals(setOf("t2"), app.disk.saved.board.pending.keys)
    }
}
