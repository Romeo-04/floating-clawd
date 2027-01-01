package app.floatingclawd

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as PhoneSettings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.Calendar
import java.util.GregorianCalendar
import kotlinx.coroutines.launch

/** Android 13+ needs a yes before anything can be shown. Asked once; after that it is in Settings. */
@Composable
fun AskToNotifyOnce(app: App, state: State) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && state.settings.remind && !state.settings.askedToNotify && !Reminder.allowed(app)) {
            app.repo.setSettings { it.copy(askedToNotify = true) }
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(app: App, state: State, onClose: () -> Unit) {
    val context = LocalContext.current
    val s = state.settings
    var allowed by remember { mutableStateOf(Reminder.allowed(app)) }
    LifecycleResumeEffect(Unit) { allowed = Reminder.allowed(app); onPauseOrDispose { } }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    fun setReminder(on: Boolean, at: Int) { app.repo.setReminder(on, at); app.scope.launch { Alarms.schedule(app) } }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Line(Modifier.selectableGroup()) {
                Label("Clawd's colour")
                for ((skin, name) in listOf(Skin.PINK to "Pink", Skin.ORANGE to "Orange")) {
                    Box(
                        Modifier.size(48.dp).selectable(s.skin == skin, role = Role.RadioButton) {
                            app.repo.setSettings { it.copy(skin = skin) }
                            app.scope.launch { app.showEverywhere() }
                        }.semantics { contentDescription = name },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(36.dp).border(2.dp, if (s.skin == skin) Cream else Color.Transparent, CircleShape).padding(5.dp).background(skin.bodyColor, CircleShape))
                    }
                }
            }
            Line(Modifier.toggleable(s.remind, role = Role.Switch) { setReminder(it, s.remindAt) }) {
                Label("Daily reminder", "One line, only when tasks are left")
                Switch(s.remind, null)
            }
            if (s.remind) {
                Line(Modifier.clickable(onClickLabel = "Change the time") { pickingTime = true }) {
                    Label("Time")
                    val at = GregorianCalendar(2000, Calendar.JANUARY, 1, s.remindAt / 60, s.remindAt % 60)
                    Text(DateFormat.getTimeFormat(context).format(at.time), color = state.settings.skin.lightColor, style = MaterialTheme.typography.bodyLarge)
                }
                if (!allowed) Line(Modifier.clickable {
                    context.startActivity(Intent(PhoneSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(PhoneSettings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Label("Notifications are off", "Tap to turn them on for Floating Clawd") }
            }
            Line(Modifier.clickable { app.scope.launch { GlanceAppWidgetManager(app).requestPinGlanceAppWidget(WidgetReceiver::class.java) } }) {
                Label("Add the widget", "Puts today's list on your home screen")
            }
            Line(Modifier) {
                Label("Signed in", state.session?.email)
                TextButton({ leaving = true }, Modifier.heightIn(min = 48.dp)) { Text("Sign out") }
            }
        }
    }

    if (pickingTime) {
        val picker = rememberTimePickerState(s.remindAt / 60, s.remindAt % 60, DateFormat.is24HourFormat(context))
        AlertDialog(
            { pickingTime = false },
            confirmButton = { Button({ setReminder(true, picker.hour * 60 + picker.minute); pickingTime = false }) { Text("Save") } },
            dismissButton = { TextButton({ pickingTime = false }) { Text("Cancel", color = Cream2) } },
            title = { Text("Remind me at", style = MaterialTheme.typography.titleLarge) },
            text = { TimePicker(picker) },
        )
    }
    if (leaving) AlertDialog(
        { leaving = false },
        confirmButton = {
            Button({ leaving = false; app.scope.launch { app.repo.signOut(); app.showEverywhere(); Alarms.schedule(app) } }) { Text("Sign out") }
        },
        dismissButton = { TextButton({ leaving = false }) { Text("Cancel", color = Cream2) } },
        title = { Text("Sign out of this phone?", style = MaterialTheme.typography.titleLarge) },
        text = {
            Text(
                when (state.waiting) {
                    0 -> "Your list stays on your laptop and in your account."
                    1 -> "1 change hasn't been sent yet and will be lost."
                    else -> "${state.waiting} changes haven't been sent yet and will be lost."
                },
                style = MaterialTheme.typography.bodyLarge,
            )
        },
    )
}

@Composable
private fun Line(modifier: Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

@Composable
private fun RowScope.Label(title: String, more: String? = null) = Column(Modifier.weight(1f)) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    if (more != null) Text(more, color = Cream2, style = MaterialTheme.typography.bodyMedium)
}
