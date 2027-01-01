package app.floatingclawd

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalTextApi::class)
private fun figtree(w: FontWeight) = Font(R.font.figtree, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
val Figtree = FontFamily(figtree(FontWeight.Normal), figtree(FontWeight.Medium), figtree(FontWeight.SemiBold))
val Pixel = FontFamily(Font(R.font.silkscreen))

val Cream = Color(CREAM)
val Cream2 = Color(CREAM_72)
val Cream3 = Color(CREAM_58)
val Line = Color(LINE)
val Fill = Color(FILL)
val Ink = Color(INK)
val Skin.bodyColor get() = Color(body)
val Skin.lightColor get() = Color(light)
/** The card colours without the see-through part: here there is nothing behind them. */
val Skin.ground get() = Brush.verticalGradient(listOf(Color(cardTop or 0xFF000000), Color(cardBottom or 0xFF000000)))

@Composable
fun Look(skin: Skin, content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.fig() = copy(fontFamily = Figtree, letterSpacing = 0.sp) // Material's spacing is made for Roboto
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = skin.bodyColor, onPrimary = Ink,
            primaryContainer = skin.bodyColor, onPrimaryContainer = Ink,
            secondaryContainer = skin.bodyColor.copy(alpha = .24f), onSecondaryContainer = Cream,
            tertiaryContainer = skin.bodyColor.copy(alpha = .24f), onTertiaryContainer = Cream,
            background = Color(skin.cardBottom or 0xFF000000), onBackground = Cream,
            surface = Color(skin.cardTop or 0xFF000000), onSurface = Cream, onSurfaceVariant = Cream2,
            surfaceContainer = Color(skin.cardTop or 0xFF000000), surfaceContainerHigh = Color(skin.cardTop or 0xFF000000),
            surfaceContainerHighest = Color(0xFF50343F).takeIf { skin == Skin.PINK } ?: Color(0xFF4A3B31),
            surfaceContainerLow = Color(skin.cardTop or 0xFF000000),
            outline = Cream3, outlineVariant = Line, error = Color(0xFFFFB4A8),
        ),
        typography = base.copy(
            bodyLarge = base.bodyLarge.fig(), bodyMedium = base.bodyMedium.fig(), bodySmall = base.bodySmall.fig(),
            labelLarge = base.labelLarge.fig(), labelMedium = base.labelMedium.fig(), labelSmall = base.labelSmall.fig(),
            titleLarge = base.titleLarge.fig(), titleMedium = base.titleMedium.fig(), titleSmall = base.titleSmall.fig(),
            headlineSmall = base.headlineSmall.fig(),
        ),
        content = content,
    )
}

@Composable
fun Clawd(mood: Mood, skin: Skin, width: Int) {
    val art = remember(mood, skin) { clawdBitmap(mood, skin, 12).asImageBitmap() }
    Image(art, contentDescription = null, Modifier.width(width.dp).height((width * SPRITE_H / SPRITE_W).dp), filterQuality = FilterQuality.None)
}

@Composable
fun PixelLabel(text: String, modifier: Modifier = Modifier, color: Color = Cream2, size: Int = 11) =
    Text(text, modifier, color = color, fontFamily = Pixel, fontSize = size.sp, lineHeight = (size + 3).sp, maxLines = 1)

@Composable
fun RoundIcon(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Cream2) =
    IconButton(onClick, modifier.size(48.dp)) { Icon(painterResource(icon), label, Modifier.size(20.dp), tint = tint) }

@Composable
fun CheckBoxArt(done: Boolean, skin: Skin) {
    val shape = RoundedCornerShape(7.dp)
    val m = Modifier.size(22.dp).clip(shape)
    if (done) Box(m.background(skin.bodyColor), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Icon(painterResource(R.drawable.ic_check), null, Modifier.size(15.dp), tint = Ink)
    } else Box(m.border(2.dp, Cream3, shape))
}

@Composable
fun fieldColors(skin: Skin) = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = skin.bodyColor, unfocusedBorderColor = Line, cursorColor = skin.lightColor,
    focusedContainerColor = Fill, unfocusedContainerColor = Fill,
    focusedPlaceholderColor = Cream2, unfocusedPlaceholderColor = Cream2,
    focusedLabelColor = skin.lightColor, unfocusedLabelColor = Cream2,
)
