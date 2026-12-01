package io.github.iamth3doctor.labyrinth.maze

/** A colour scheme. Walls, floor and fog change together. Colours are linear RGB 0..1. */
class Theme(
    val key: String,
    val fog: FloatArray,
    val floor: FloatArray,
    val ceiling: FloatArray,
    /** Walls facing east/west, and north/south: two tones give flat-shaded depth. */
    val wallA: FloatArray,
    val wallB: FloatArray,
    /** Edge (line) colours; sections alternate between them. */
    val edges: Array<FloatArray>,
    val fogStart: Float,
    val fogEnd: Float,
) {
    companion object {
        private fun rgb(hex: Int) = floatArrayOf(
            ((hex shr 16) and 0xff) / 255f,
            ((hex shr 8) and 0xff) / 255f,
            (hex and 0xff) / 255f,
        )

        val INK = Theme(
            "ink",
            fog = rgb(0xEEEAE0), floor = rgb(0xD9D4C7), ceiling = rgb(0xE6E1D5),
            wallA = rgb(0xF4F1EA), wallB = rgb(0xC9C3B4),
            edges = arrayOf(rgb(0x15140F), rgb(0x2B2A24), rgb(0x15140F), rgb(0x45413A)),
            fogStart = 2.2f, fogEnd = 11f,
        )
        val NEON = Theme(
            "neon",
            fog = rgb(0x000000), floor = rgb(0x05040B), ceiling = rgb(0x030308),
            wallA = rgb(0x0B0A16), wallB = rgb(0x07060F),
            edges = arrayOf(rgb(0x19F0FF), rgb(0xFF2BD6), rgb(0x8B5BFF), rgb(0x3DFF9A)),
            fogStart = 2.5f, fogEnd = 11.5f,
        )
        val DEEP = Theme(
            "deep",
            fog = rgb(0x030B1E), floor = rgb(0x0A2350), ceiling = rgb(0x061638),
            wallA = rgb(0x1A4A9A), wallB = rgb(0x0F3172),
            edges = arrayOf(rgb(0x8FD3FF), rgb(0x5FA8FF), rgb(0xB7E6FF), rgb(0x6FC1FF)),
            fogStart = 1.8f, fogEnd = 10.5f,
        )
        val AMBER = Theme(
            "amber",
            fog = rgb(0x140A02), floor = rgb(0x4A2A0C), ceiling = rgb(0x2C1806),
            wallA = rgb(0x9A5A16), wallB = rgb(0x6A3A0C),
            edges = arrayOf(rgb(0xFFC15A), rgb(0xFFA733), rgb(0xFFDB8C), rgb(0xFF9F2E)),
            fogStart = 1.8f, fogEnd = 10.5f,
        )
        val VERDIGRIS = Theme(
            "verdigris",
            fog = rgb(0x0B1714), floor = rgb(0x1E3B33), ceiling = rgb(0x152A25),
            wallA = rgb(0x3E7A68), wallB = rgb(0x2A5A4C),
            edges = arrayOf(rgb(0xC8F2E2), rgb(0x9FE0C8), rgb(0xE3B873), rgb(0xA8E6D0)),
            fogStart = 1.8f, fogEnd = 10.5f,
        )

        val ALL = listOf(NEON, INK, DEEP, AMBER, VERDIGRIS)
        fun byKey(key: String?) = ALL.firstOrNull { it.key == key } ?: NEON
    }
}
