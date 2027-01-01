package app.floatingclawd

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

class WidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ClawdWidget()
}

/** Layout B from design/android-widget-mock.html: Clawd stands on the card, the add bar sits at the bottom. */
class ClawdWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.app
        provideContent {
            val state by app.repo.state.collectAsState()
            WidgetBody(state, app.repo.today())
        }
    }
}

private val ID = ActionParameters.Key<String>("id")
private val DONE = ActionParameters.Key<Boolean>("done")

class TickAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        context.app.repo.setDone(parameters[ID] ?: return, parameters[DONE] ?: return)
        context.app.afterEdit()
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = context.app.afterEdit()
}

@Composable
internal fun WidgetBody(state: State, today: LocalDate, hour: Int = LocalTime.now().hour) {
    val size = LocalSize.current
    val view = state.view(today)
    val skin = state.settings.skin
    val mood = pickMood(view, hour, state.saved.offline, state.signedIn)
    val tall = size.height >= 290.dp
    Column(GlanceModifier.fillMaxSize()) {
        if (tall) {
            Box(GlanceModifier.fillMaxWidth().height(58.dp).padding(end = 26.dp), contentAlignment = Alignment.BottomEnd) {
                Clawd(mood, skin, 91.dp, 58.dp)
            }
        }
        Column(
            GlanceModifier.fillMaxWidth().defaultWeight()
                .background(ImageProvider(if (skin == Skin.PINK) R.drawable.card_pink else R.drawable.card_orange), ContentScale.FillBounds),
        ) {
            if (!state.signedIn) SignedOut(skin) else {
                Header(state, view, today, mood, tall, size.width)
                if (tall && view.total > 0) Progress(view, skin, size.width)
                if (view.total == 0) Empty() else TaskList(view, today, skin, GlanceModifier.defaultWeight())
                if (tall) AddBar(skin)
            }
        }
    }
}

@Composable
private fun Clawd(mood: Mood, skin: Skin, w: Dp, h: Dp) {
    val cell = (w.value * LocalContext.current.resources.displayMetrics.density / SPRITE_W).roundToInt().coerceIn(1, 20)
    Image(ImageProvider(clawdBitmap(mood, skin, cell)), contentDescription = null, GlanceModifier.size(w, h))
}

@Composable
private fun ColumnScope.SignedOut(skin: Skin) = Column(
    GlanceModifier.fillMaxWidth().defaultWeight().padding(16.dp).clickable(actionStartActivity<MainActivity>()),
    verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text("Sign in to see your list", style = text(16, CREAM))
    Spacer(GlanceModifier.height(14.dp))
    Box(
        GlanceModifier.height(48.dp).width(104.dp).background(ImageProvider(R.drawable.button), colorFilter = tint(skin.body)),
        contentAlignment = Alignment.Center,
    ) { Text("Sign in", style = text(15, INK, FontWeight.Medium)) }
}

@Composable
private fun ColumnScope.Empty() = Box(GlanceModifier.fillMaxWidth().defaultWeight().padding(16.dp), contentAlignment = Alignment.Center) {
    Text("Nothing yet. What's first?", style = text(16, CREAM))
}

@Composable
private fun Header(state: State, view: TodayView, today: LocalDate, mood: Mood, tall: Boolean, width: Dp) {
    val meta = when {
        state.saved.offline -> if (state.waiting > 0) "OFFLINE · ${state.waiting} WAITING" else "OFFLINE"
        view.total > 0 && view.open.isEmpty() -> if (tall) "ALL DONE FOR TODAY" else "ALL DONE"
        else -> dateLabel(today)
    }
    Row(
        GlanceModifier.fillMaxWidth().padding(start = if (tall) 20.dp else 14.dp, top = if (tall) 8.dp else 4.dp, end = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!tall) {
            Clawd(mood, state.settings.skin, 63.dp, 40.dp)
            Spacer(GlanceModifier.width(10.dp))
        }
        Column(GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>()).padding(vertical = 4.dp)) {
            Text("Today", style = text(20, CREAM, FontWeight.Medium))
            Spacer(GlanceModifier.height(5.dp))
            PixelText(meta, 11, CREAM_72)
        }
        if (view.total > 0 && (tall || width >= 250.dp)) PixelText("${view.done.size}", 20, CREAM, "/${view.total}", CREAM_58)
        if (tall) IconButton(R.drawable.ic_sync, "Refresh", 20.dp, GlanceModifier.clickable(actionRunCallback<RefreshAction>()))
        else Box(
            GlanceModifier.size(48.dp).clickable(actionStartActivity<AddActivity>()).semantics { contentDescription = "Add a task" },
            contentAlignment = Alignment.Center,
        ) {
            Box(GlanceModifier.size(40.dp).background(ImageProvider(R.drawable.button), colorFilter = tint(state.settings.skin.body)), contentAlignment = Alignment.Center) {
                Image(ImageProvider(R.drawable.ic_plus), null, GlanceModifier.size(22.dp), colorFilter = tint(INK))
            }
        }
    }
}

@Composable
private fun IconButton(icon: Int, label: String, size: Dp, modifier: GlanceModifier) =
    Box(modifier.size(48.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Image(ImageProvider(icon), null, GlanceModifier.size(size), colorFilter = tint(CREAM_SOLID))
    }

/** One bar per task. Drawn as a picture because a widget row holds at most ten children. */
@Composable
private fun Progress(view: TodayView, skin: Skin, width: Dp) {
    val d = LocalContext.current.resources.displayMetrics.density
    val w = ((width.value - 40) * d).roundToInt().coerceAtLeast(1)
    val h = (6 * d).roundToInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val n = view.total
    val gap = minOf(4 * d, w / (3f * n))
    val each = (w - gap * (n - 1)) / n
    repeat(n) {
        paint.color = (if (it < view.done.size) skin.body else LINE).toInt()
        val x = it * (each + gap)
        canvas.drawRoundRect(RectF(x, 0f, x + each, h.toFloat()), d, d, paint)
    }
    Column {
        Spacer(GlanceModifier.height(4.dp))
        Image(ImageProvider(bmp), null, GlanceModifier.fillMaxWidth().height(6.dp).padding(horizontal = 20.dp), ContentScale.FillBounds)
        Spacer(GlanceModifier.height(6.dp))
    }
}

@Composable
private fun TaskList(view: TodayView, today: LocalDate, skin: Skin, modifier: GlanceModifier) = LazyColumn(modifier.fillMaxWidth()) {
    items(view.open.size, { stableId(view.open[it].id) }) { i -> TaskRow(view.open[i], today, skin) }
    if (view.done.isNotEmpty()) item(0L) {
        Row(GlanceModifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelText("DONE · ${view.done.size}", 11, CREAM_72)
            Spacer(GlanceModifier.width(10.dp))
            Box(GlanceModifier.defaultWeight().height(1.dp).background(Color(LINE))) {}
        }
    }
    items(view.done.size, { stableId(view.done[it].id) }) { i -> TaskRow(view.done[i], today, skin) }
}

// Glance keeps the lowest negative numbers for itself.
private fun stableId(id: String) = (id.hashCode().toLong() shl 20 xor id.reversed().hashCode().toLong()) and Long.MAX_VALUE or 1L

@Composable
private fun TaskRow(task: Task, today: LocalDate, skin: Skin) = Row(
    // At least 48 dp tall: a 22 dp box with 13 dp above and below
    GlanceModifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)
        .clickable(actionRunCallback<TickAction>(actionParametersOf(ID to task.id, DONE to !task.done)))
        .semantics { contentDescription = "${task.title}, ${if (task.done) "done. Tap to untick" else "not done. Tap to tick"}" },
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(GlanceModifier.size(22.dp, 38.dp), contentAlignment = Alignment.Center) {
        if (task.done) {
            Image(ImageProvider(R.drawable.box_on), null, GlanceModifier.size(22.dp), colorFilter = tint(skin.body))
            Image(ImageProvider(R.drawable.ic_check), null, GlanceModifier.size(15.dp), colorFilter = tint(INK))
        } else Image(ImageProvider(R.drawable.box_off), null, GlanceModifier.size(22.dp))
    }
    Spacer(GlanceModifier.width(14.dp))
    Text(
        task.title, GlanceModifier.defaultWeight(), maxLines = 2,
        style = if (task.done) text(16, CREAM_58).copy(textDecoration = TextDecoration.LineThrough) else text(16, CREAM),
    )
    val tag = if (task.done) null else rolloverTag(task.forDate, today)
    if (tag != null) {
        Spacer(GlanceModifier.width(8.dp))
        // The day is enough here; the app has room for the whole word.
        PixelText(if (tag == "YESTERDAY") today.minusDays(1).dayOfWeek.short() else tag, 10, skin.light, pill = skin.body and 0xFFFFFF or 0x2E000000)
    }
}

@Composable
private fun AddBar(skin: Skin) = Box(GlanceModifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp, end = 12.dp, bottom = 12.dp)) {
    Row(
        GlanceModifier.fillMaxWidth().height(48.dp).background(ImageProvider(R.drawable.bar), ContentScale.FillBounds)
            .padding(horizontal = 14.dp).clickable(actionStartActivity<AddActivity>()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(ImageProvider(R.drawable.ic_plus), null, GlanceModifier.size(20.dp), colorFilter = tint(skin.light))
        Spacer(GlanceModifier.width(12.dp))
        Text("What's next?", style = text(16, CREAM_72))
    }
}

private fun text(size: Int, color: Long, weight: FontWeight = FontWeight.Normal) =
    TextStyle(color = ColorProvider(Color(color)), fontSize = size.sp, fontWeight = weight)

private fun tint(color: Long) = ColorFilter.tint(ColorProvider(Color(color)))

/** Widgets can't load fonts, so the small Silkscreen labels are drawn as pictures. They still grow with the phone's text size. */
@Composable
private fun PixelText(a: String, size: Int, colorA: Long, b: String = "", colorB: Long = colorA, pill: Long? = null) {
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.resources.getFont(R.font.silkscreen)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size.toFloat(), metrics)
    }
    val padX = if (pill != null) 8 * metrics.density else 0f
    val padY = if (pill != null) 5 * metrics.density else 0f
    val cap = paint.textSize * .72f
    val widthA = paint.measureText(a)
    val w = (widthA + paint.measureText(b) + 2 * padX).roundToInt().coerceAtLeast(1)
    val h = (cap + 2 * padY + 2).roundToInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    Canvas(bmp).run {
        if (pill != null) {
            paint.color = pill.toInt()
            drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), h / 2f, h / 2f, paint)
        }
        paint.color = colorA.toInt()
        drawText(a, padX, padY + cap + 1, paint)
        paint.color = colorB.toInt()
        drawText(b, padX + widthA, padY + cap + 1, paint)
    }
    Image(ImageProvider(bmp), a + b, GlanceModifier.size((w / metrics.density).dp, (h / metrics.density).dp))
}
