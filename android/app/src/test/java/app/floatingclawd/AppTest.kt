package app.floatingclawd

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h740dp-xxhdpi")
class AppTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<TestApp>()
    private var screen: ActivityScenario<*>? = null
    @After fun close() { screen?.close() }

    private fun open(saved: Saved = saved(sampleDay()), session: Session? = ANA, to: Class<out ComponentActivity> = MainActivity::class.java) {
        app.start(saved, session)
        screen = ActivityScenario.launch(to)
        ui.waitForIdle()
    }
    private fun view(): TodayView = app.repo.state.value.view(LocalDate.now())
    private fun snap(name: String) = ui.runOnIdle { shotOfTop("app-$name") }

    @Test fun `a wrong password explains itself, the right one opens the list`() {
        open(Saved(settings = Settings(askedToNotify = true)), session = null)
        snap("sign-in")
        ui.onNodeWithText("Email").performTextInput("ana@example.com")
        ui.onNodeWithText("Password").performTextInput("nope")
        ui.onNodeWithText("Sign in").performClick()
        ui.waitUntil { ui.onAllNodesWithText("That email and password don't match.").fetchSemanticsNodes().isNotEmpty() }
        snap("sign-in-wrong")
        ui.onNode(hasText("Password") and hasSetTextAction()).performTextReplacement("clawd-test")
        ui.onNodeWithText("Sign in").performClick()
        ui.waitUntil { ui.onAllNodesWithText("Nothing yet. What's first?").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("ana", app.disk.session?.userId)
    }

    @Test fun `no connection is not blamed on the password`() {
        open(Saved(settings = Settings(askedToNotify = true)), session = null)
        app.down = true
        ui.onNodeWithText("Email").performTextInput("ana@example.com")
        ui.onNodeWithText("Password").performTextInput("clawd-test")
        ui.onNodeWithText("Sign in").performClick()
        ui.waitUntil { ui.onAllNodesWithText("Can't reach the server", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `tick, add, move, delete and undo`() {
        open()
        snap("list")
        ui.onNodeWithText("Reply to group chat").assertIsOff().performClick()
        ui.waitUntil { view().done.any { it.title == "Reply to group chat" } }

        ui.onNodeWithContentDescription("New task").performTextInput("Buy milk")
        ui.onNodeWithContentDescription("New task").performImeAction()
        ui.waitUntil { view().open.last().title == "Buy milk" }

        ui.onNodeWithContentDescription("More for Buy milk").performClick()
        ui.onNodeWithText("Move up").performClick()
        ui.waitUntil { view().open.map { it.title }.let { it.indexOf("Buy milk") == it.size - 2 } }

        ui.onNodeWithContentDescription("More for Buy milk").performClick()
        ui.onNodeWithText("Rename").performClick()
        val asked = shadowOf(app).nextStartedActivity
        assertEquals(RenameActivity::class.java.name, asked.component?.className)
        assertEquals(view().open.single { it.title == "Buy milk" }.id, asked.getStringExtra("task"))

        ui.onNodeWithContentDescription("More for Buy milk").performClick()
        ui.onNodeWithText("Delete").performClick()
        ui.waitUntil { view().open.none { it.title == "Buy milk" } }
        ui.onNodeWithText("Undo").performClick()
        ui.waitUntil { view().open.any { it.title == "Buy milk" } }
    }

    @Test fun `rename opens with the old name and saves the new one`() {
        app.start(saved(sampleDay()))
        screen = ActivityScenario.launch<RenameActivity>(Intent(app, RenameActivity::class.java).putExtra("task", "t3"))
        ui.onNode(hasText("Book the dentist and ask about Saturday")).assertIsDisplayed()
        snap("rename")
        ui.onNodeWithContentDescription("Task name").performTextReplacement(" ")
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Type something first").assertIsDisplayed()
        ui.onNodeWithContentDescription("Task name").performTextReplacement("Book the dentist")
        ui.onNodeWithText("Save").performClick()
        ui.waitUntil { view().open.single { it.id == "t3" }.title == "Book the dentist" }
        screen!!.onActivity { assertTrue(it.isFinishing) }
    }

    @Test fun `an empty task is refused in words`() {
        open(saved(emptyList()))
        ui.onNodeWithContentDescription("Add task").performClick()
        ui.onNodeWithText("Type something first").assertIsDisplayed()
        snap("empty")
    }

    @Test fun `offline shows what is waiting`() {
        app.down = true
        open(saved(sampleDay(), pending = 2, offline = true, settings = Settings(skin = Skin.ORANGE, askedToNotify = true)))
        ui.onNodeWithText("OFFLINE · 2 WAITING").assertIsDisplayed()
        snap("offline-orange")
    }

    @Test fun `settings change the colour and the reminder, and sign out clears the phone`() {
        open()
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.waitForIdle()
        snap("settings")
        ui.onNodeWithContentDescription("Orange").performClick()
        assertEquals(Skin.ORANGE, app.disk.saved.settings.skin)
        ui.onNodeWithText("Daily reminder").performClick()
        assertFalse(app.disk.saved.settings.remind)
        ui.onNodeWithText("Sign out").performClick()
        ui.onNode(hasText("Sign out") and hasAnyAncestor(isDialog()) and androidx.compose.ui.test.hasClickAction() and hasAnyAncestor(androidx.compose.ui.test.hasAnyDescendant(hasText("Sign out of this phone?")))).performClick()
        ui.waitUntil { app.disk.session == null }
        assertEquals(Board(), app.disk.saved.board)
    }

    @Test fun `the widget's pop-up adds a task and closes`() {
        open(to = AddActivity::class.java)
        snap("popup")
        ui.onNodeWithContentDescription("New task").performTextInput("From the widget")
        ui.onNodeWithText("Add").performClick()
        ui.waitUntil { view().open.last().title == "From the widget" }
        screen!!.onActivity { assertTrue(it.isFinishing) }
    }

    // ---- reminder ----

    private val notices = app.getSystemService(NotificationManager::class.java)
    private fun lines() = shadowOf(notices).allNotifications.map { it.extras.getCharSequence("android.title").toString() }
    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @Test fun `the reminder is one line, follows the list, and leaves when all is done`() {
        allow()
        app.start(saved(sampleDay()))
        Reminder.show(app)
        assertEquals(listOf("3 tasks left today"), lines())
        val n = shadowOf(notices).allNotifications.single()
        assertNull(n.extras.getCharSequence("android.text"))
        assertNull(n.actions)
        app.repo.setDone("t1", true); app.repo.setDone("t2", true)
        Reminder.refresh(app)
        assertEquals(listOf("1 left: Book the dentist and ask about Saturday"), lines())
        app.repo.setDone("t3", true)
        Reminder.refresh(app)
        assertEquals(emptyList<String>(), lines())
    }

    @Test fun `nothing left, signed out or not allowed means no reminder`() {
        app.start(saved(sampleDay()))
        Reminder.show(app)
        assertEquals("not allowed", emptyList<String>(), lines())
        allow()
        Reminder.refresh(app)
        assertEquals("refresh never brings one up", emptyList<String>(), lines())
        sampleDay().forEach { app.repo.setDone(it.id, true) }
        Reminder.show(app)
        assertEquals("all done", emptyList<String>(), lines())
    }

    @Suppress("DEPRECATION")
    @Test fun `the alarm reminds once, and turning it off cancels it`() {
        allow()
        app.start(saved(sampleDay()))
        val am = app.getSystemService(AlarmManager::class.java)
        val alarms = shadowOf(am)
        Alarms.schedule(app)
        assertEquals(3, alarms.scheduledAlarms.size) // midnight, and the reminder twice
        repeat(2) {
            val fired = alarms.scheduledAlarms.map { a -> shadowOf(a.operation).savedIntent }.first { i -> i.action == Alarms.REMIND }
            alarms.scheduledAlarms.toList().forEach { a -> am.cancel(a.operation!!) }
            app.deliver(fired)
            waitFor { alarms.scheduledAlarms.size == 3 } // setting the next ones is the last thing the receiver does
            assertEquals("the next alarms are set", 3, alarms.scheduledAlarms.size)
            assertEquals(if (it == 0) listOf("3 tasks left today") else emptyList(), lines())
            notices.cancelAll()
        }
        app.repo.setReminder(false, 18 * 60)
        Alarms.schedule(app)
        assertEquals(1, alarms.scheduledAlarms.size)
    }
}
