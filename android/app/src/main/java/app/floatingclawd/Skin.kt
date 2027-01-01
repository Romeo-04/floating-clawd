package app.floatingclawd

import kotlinx.serialization.Serializable

/** Clawd's colour and the card tinted to match it. The laptop keeps its own choice. */
@Serializable
enum class Skin(val body: Long, val shade: Long, val light: Long, val cardTop: Long, val cardBottom: Long, val edge: Long) {
    PINK(0xFFE98BB0, 0xFFC8668F, 0xFFF4AECA, 0xED3E2431, 0xEB26171F, 0x2EFFE1EE),
    ORANGE(0xFFD97757, 0xFFB85C3E, 0xFFE58A68, 0xED382B23, 0xEB221A16, 0x2EFFF0E1),
}

const val INK = 0xFF1A1410
const val CREAM = 0xFFF5EFE6
const val CREAM_72 = 0xB8F5EFE6
const val CREAM_SOLID = 0xFFBFB5B0 // CREAM_72 on the card: a widget tint ignores transparency
const val CREAM_58 = 0x94F5EFE6
const val LINE = 0x26F5EFE6
const val FILL = 0x14F5EFE6
