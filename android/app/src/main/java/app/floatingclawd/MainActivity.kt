package app.floatingclawd

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val POLL_MS = 5_000L

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by app.repo.state.collectAsStateWithLifecycle()
            Look(state.settings.skin) {
                Box(Modifier.fillMaxSize().background(state.settings.skin.ground), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 600.dp).fillMaxSize().safeDrawingPadding()) {
                        if (state.signedIn) ListScreen(app, state) else SignInScreen(app, state.settings.skin)
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInScreen(app: App, skin: Skin) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // never saved with the screen state
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit() {
        if (busy) return
        if (email.isBlank() || password.isEmpty()) { error = "Fill in your email and password"; return }
        busy = true
        error = null
        scope.launch {
            try {
                app.repo.signIn(email, password)
                app.scope.launch { app.showEverywhere(); app.sync(); Alarms.schedule(app) }
            } catch (e: ApiError.Offline) {
                error = "Can't reach the server. Check your connection and try again."
            } catch (e: ApiError.Refused) {
                error = if (e.status == 400) "That email and password don't match." else e.message
            } finally { busy = false }
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Clawd(if (busy) Mood.COFFEE else Mood.IDLE, skin, 132)
        Spacer(Modifier.height(20.dp))
        Text("Sign in to see your list", Modifier.semantics { heading() }, color = Cream, fontSize = 24.sp, lineHeight = 30.sp, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text("Use the same email and password as on your laptop.", color = Cream2, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            email, { email = it; error = null }, Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
            label = { Text("Email") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(skin),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            password, { password = it; error = null }, Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
            label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(skin),
            visualTransformation = PasswordVisualTransformation(),
            isError = error != null, supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
        Spacer(Modifier.height(16.dp))
        Button({ submit() }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy, shape = RoundedCornerShape(16.dp)) {
            Text(if (busy) "Signing in…" else "Sign in", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ListScreen(app: App, state: State) {
    val skin = state.settings.skin
    val repo = app.repo
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var today by remember { mutableStateOf(repo.today()) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    // While the list is on screen, ask for changes every few seconds. Also turns the page at midnight.
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                today = repo.today()
                app.scope.launch { app.sync() }.join()
                delay(POLL_MS)
            }
        }
    }
    AskToNotifyOnce(app, state)
    fun changed() { app.scope.launch { app.afterEdit() } }

    val view = state.view(today)
    val mood = pickMood(view, LocalTime.now().hour, state.saved.offline, signedIn = true)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 16.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 12.dp)) {
                PixelLabel(
                    when {
                        state.saved.offline && state.waiting > 0 -> "OFFLINE · ${state.waiting} WAITING"
                        state.saved.offline -> "OFFLINE"
                        else -> dateLabel(today)
                    },
                )
                Text("Today", Modifier.padding(top = 4.dp).semantics { heading() }, color = Cream, fontSize = 28.sp, lineHeight = 34.sp, fontFamily = Figtree, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        view.total == 0 -> "Nothing planned"
                        view.open.isEmpty() -> "All done for today"
                        else -> "${view.done.size} of ${view.total} done"
                    },
                    color = Cream2, style = MaterialTheme.typography.bodyLarge,
                )
            }
            Clawd(mood, skin, 104)
            RoundIcon(R.drawable.ic_settings, "Settings", { settingsOpen = true })
        }
        if (view.total > 0) Row(Modifier.fillMaxWidth().padding(20.dp, 14.dp, 20.dp, 6.dp), Arrangement.spacedBy(if (view.total > 20) 1.dp else 4.dp)) {
            repeat(view.total) {
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(1.dp)).background(if (it < view.done.size) skin.bodyColor else Line))
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (view.total == 0) Text("Nothing yet. What's first?", Modifier.align(Alignment.Center), color = Cream, style = MaterialTheme.typography.bodyLarge)
            else LazyColumn(Modifier.fillMaxSize()) {
                fun remove(t: Task) {
                    repo.setDeleted(t.id, true)
                    changed()
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        if (snackbar.showSnackbar("Task deleted", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                            repo.setDeleted(t.id, false)
                            changed()
                        }
                    }
                }
                itemsIndexed(view.open, { _, t -> t.id }) { i, t ->
                    TaskLine(
                        t, rolloverTag(t.forDate, today), skin, Modifier.animateItem(),
                        onTick = { repo.setDone(t.id, true); changed() },
                        onRename = { RenameActivity.open(context, t.id) }, onDelete = { remove(t) },
                        onUp = if (i > 0) ({ repo.move(t.id, -1); changed() }) else null,
                        onDown = if (i < view.open.lastIndex) ({ repo.move(t.id, 1); changed() }) else null,
                    )
                }
                if (view.done.isNotEmpty()) item("done") {
                    Row(Modifier.animateItem().fillMaxWidth().padding(20.dp, 12.dp, 20.dp, 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        PixelLabel("DONE · ${view.done.size}")
                        HorizontalDivider(color = Line)
                    }
                }
                itemsIndexed(view.done, { _, t -> t.id }) { _, t ->
                    TaskLine(
                        t, null, skin, Modifier.animateItem(), onTick = { repo.setDone(t.id, false); changed() },
                        onRename = { RenameActivity.open(context, t.id) }, onDelete = { remove(t) }, onUp = null, onDown = null,
                    )
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        Composer(skin) { text -> repo.add(text).also { if (it is Title.Ok) changed() } }
    }

    if (settingsOpen) SettingsSheet(app, state) { settingsOpen = false }
}

@Composable
private fun TaskLine(
    task: Task, tag: String?, skin: Skin, modifier: Modifier, onTick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
    onUp: (() -> Unit)?, onDown: (() -> Unit)?,
) = Row(modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(
        Modifier.weight(1f).toggleable(task.done, role = Role.Checkbox) { onTick() }.heightIn(min = 52.dp).padding(start = 20.dp, top = 6.dp, bottom = 6.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        CheckBoxArt(task.done, skin)
        Text(
            task.title, Modifier.weight(1f), color = if (task.done) Cream3 else Cream, fontSize = 16.sp, lineHeight = 21.sp, fontFamily = Figtree,
            textDecoration = if (task.done) TextDecoration.LineThrough else null,
        )
        if (tag != null) PixelLabel(tag, Modifier.clip(RoundedCornerShape(99.dp)).background(skin.bodyColor.copy(alpha = .18f)).padding(8.dp, 4.dp), skin.lightColor, 10)
    }
    Box {
        var open by remember { mutableStateOf(false) }
        RoundIcon(R.drawable.ic_more, "More for ${task.title}", { open = true })
        DropdownMenu(open, { open = false }) {
            @Composable fun Choice(label: String, act: () -> Unit) =
                DropdownMenuItem({ Text(label, style = MaterialTheme.typography.bodyLarge) }, { open = false; act() })
            Choice("Rename", onRename)
            onUp?.let { Choice("Move up", it) }
            onDown?.let { Choice("Move down", it) }
            Choice("Delete", onDelete)
        }
    }
}

@Composable
private fun Composer(skin: Skin, onAdd: (String) -> Title) {
    var text by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    fun submit() = when (val t = onAdd(text)) {
        is Title.Ok -> { text = ""; error = null }
        is Title.Bad -> error = t.why
    }
    OutlinedTextField(
        text, { text = it; error = null },
        Modifier.fillMaxWidth().padding(12.dp, 6.dp, 12.dp, 12.dp).semantics { contentDescription = "New task" },
        placeholder = { Text("What's next?") }, singleLine = true, shape = RoundedCornerShape(18.dp), colors = fieldColors(skin),
        isError = error != null, supportingText = error?.let { { Text(it) } },
        textStyle = TextStyle(color = Cream, fontFamily = Figtree, fontSize = 16.sp),
        trailingIcon = {
            FilledIconButton({ submit() }, Modifier.padding(end = 4.dp).minimumInteractiveComponentSize().size(40.dp), shape = RoundedCornerShape(12.dp), colors = IconButtonDefaults.filledIconButtonColors(skin.bodyColor, Ink)) {
                Icon(painterResource(R.drawable.ic_plus), "Add task", Modifier.size(22.dp))
            }
        },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }), // keeps the keyboard up for the next one
    )
}
