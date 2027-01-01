package app.floatingclawd

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint

// Clawd's pixel art, the same grid as desktop/src/core/sprite.js: a 16x10 body, x -3..18 and y -4..9.
const val SPRITE_W = 22
const val SPRITE_H = 14
private const val MIN_X = -3
private const val MIN_Y = -4

private val SHARED = mapOf(
    'e' to 0xFF1A1410, 'w' to 0xFFF5EFE6, 'W' to 0x8CF5EFE6, 'm' to 0xFFF1E6D2, 'M' to 0xFFD9C3A5,
    'c' to 0xFF4A2C1D, 'y' to 0xFFF7C96B, 'Y' to 0xFFF29E6B, 'b' to 0xFF8EC5E8,
)

fun clawdPixels(mood: Mood): Map<Pair<Int, Int>, Char> {
    val px = LinkedHashMap<Pair<Int, Int>, Char>()
    fun put(x: Int, y: Int, k: Char) { px[x to y] = k }

    for (y in 0..7) for (x in 2..13) put(x, y, 'o')
    for (x in 2..12) put(x, 0, 'h')
    for (y in 0..7) put(13, y, 's')
    for (x in 2..13) put(x, 7, 's')
    for (x in listOf(3, 5, 10, 12)) { put(x, 8, 'o'); put(x, 9, 's') }

    if (mood == Mood.CELEBRATE) {
        for (y in 1..3) { put(0, y, 'o'); put(1, y, 'o'); put(14, y, 'o'); put(15, y, 's') }
        put(0, 0, 'o'); put(15, 0, 's')
    } else {
        put(0, 4, 'o'); put(1, 4, 'o'); put(0, 5, 's'); put(1, 5, 's')
        put(14, 4, 'o'); put(15, 4, 's'); put(14, 5, 's'); put(15, 5, 's')
    }

    val eyes = listOf(4, 11)
    fun open() = eyes.forEach { put(it, 2, 'e'); put(it, 3, 'e') }
    fun smile() = eyes.forEach { put(it, 2, 'e'); put(it - 1, 3, 'e'); put(it + 1, 3, 'e') }
    when (mood) {
        Mood.IDLE -> open()
        Mood.OFFLINE -> {
            open()
            listOf(16 to -1, 15 to 0, 16 to 0, 15 to 1, 16 to 1).forEach { put(it.first, it.second, 'b') }
        }
        Mood.SLEEPY -> {
            eyes.forEach { put(it - 1, 4, 'e'); put(it, 4, 'e'); put(it + 1, 4, 'e') }
            listOf(15 to -4, 16 to -4, 17 to -4, 16 to -3, 15 to -2, 16 to -2, 17 to -2).forEach { put(it.first, it.second, 'w') }
            put(18, 0, 'W')
        }
        Mood.CELEBRATE -> {
            smile()
            for ((x, k) in listOf(-1 to 'y', 17 to 'Y')) {
                put(x, -2, k); put(x - 1, -2, k); put(x + 1, -2, k); put(x, -3, k); put(x, -1, k)
            }
            put(16, 4, 'y'); put(-2, 3, 'Y'); put(7, -3, 'y'); put(9, -4, 'Y')
        }
        Mood.COFFEE -> {
            smile()
            for (y in 3..6) for (x in -3..-1) put(x, y, 'm')
            put(-2, 3, 'c'); for (y in 4..6) put(-1, y, 'M')
            put(-2, 1, 'W'); put(-3, 0, 'W'); put(-2, -1, 'W'); put(-1, -2, 'W')
        }
    }
    return px
}

/** One bitmap pixel block per grid cell, so the edges stay sharp. */
fun clawdBitmap(mood: Mood, skin: Skin, cell: Int): Bitmap {
    val body = mapOf('o' to skin.body, 's' to skin.shade, 'h' to skin.light)
    val bmp = Bitmap.createBitmap(SPRITE_W * cell, SPRITE_H * cell, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint()
    for ((at, k) in clawdPixels(mood)) {
        paint.color = (body[k] ?: SHARED.getValue(k)).toInt()
        val x = (at.first - MIN_X) * cell.toFloat()
        val y = (at.second - MIN_Y) * cell.toFloat()
        canvas.drawRect(x, y, x + cell, y + cell, paint)
    }
    return bmp
}
