package app.floatingclawd

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Typing isn't possible inside a widget, so its add bar opens this over the home screen. */
open class AddActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = app.repo.state.value
        if (!state.signedIn) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        val id = intent.getStringExtra(TASK_ID)
        val old = id?.let { state.saved.board.rows[it] }
        if (id != null && (old == null || old.deleted)) { finish(); return }
        enableEdgeToEdge()
        val skin = state.settings.skin
        setContent {
            Look(skin) {
                var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(old?.title.orEmpty(), TextRange(old?.title.orEmpty().length))) }
                var error by rememberSaveable { mutableStateOf<String?>(null) }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                fun submit() = when (val t = if (id == null) app.repo.add(text.text) else app.repo.rename(id, text.text)) {
                    is Title.Bad -> error = t.why
                    is Title.Ok -> { app.scope.launch { app.afterEdit() }; finish() }
                }
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.fillMaxSize().background(Color(0x800A0608))
                            .clickable(remember { MutableInteractionSource() }, indication = null) { finish() }
                            .clearAndSetSemantics { }, // Cancel already says this to a screen reader
                    )
                    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = BiasAlignment(0f, -.2f)) {
                        val shape = RoundedCornerShape(28.dp)
                        Column(
                            Modifier.widthIn(max = 480.dp).fillMaxWidth().clip(shape).background(skin.ground)
                                .border(1.dp, Color(skin.edge), shape).pointerInput(Unit) { }.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(if (id == null) "Add to today" else "Rename task", color = Cream, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                            OutlinedTextField(
                                text, { text = it; error = null },
                                Modifier.fillMaxWidth().heightIn(min = 52.dp).focusRequester(focus).semantics { contentDescription = if (id == null) "New task" else "Task name" },
                                placeholder = { Text("What's next?") }, singleLine = id == null, maxLines = if (id == null) 1 else 4,
                                isError = error != null, supportingText = error?.let { { Text(it) } },
                                textStyle = TextStyle(color = Cream, fontFamily = Figtree, fontSize = 16.sp),
                                shape = RoundedCornerShape(16.dp), colors = fieldColors(skin),
                                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submit() }),
                            )
                            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                                TextButton({ finish() }, Modifier.heightIn(min = 48.dp)) { Text("Cancel", color = Cream2) }
                                Button({ submit() }, Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp)) { Text(if (id == null) "Add" else "Save", fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val TASK_ID = "task"

/** The same pop-up over the list. Its own class, so an add pop-up left open can't turn into a rename. */
class RenameActivity : AddActivity() {
    companion object {
        fun open(from: Context, id: String) = from.startActivity(Intent(from, RenameActivity::class.java).putExtra(TASK_ID, id))
    }
}
