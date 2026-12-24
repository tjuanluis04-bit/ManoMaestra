package com.manomaestra.studio.engine

enum class HandFinish { FLAT, GLOSS, NEON, DOTS, KAWAII, COMIC, PIXEL, FANTASY, METAL, ROCK }

data class HandStyle(
    val id: String,
    val name: String,
    val fill: Int,
    val fill2: Int,
    val shade: Int,
    val outline: Int,
    val accent: Int,
    val finish: HandFinish = HandFinish.FLAT,
    val stitches: Boolean = false,
    val stroke: Float = 7f
)

object HandStyles {
    private fun c(argb: Long): Int = argb.toInt()

    private fun flat(
        id: String, name: String, fill: Long, shade: Long, outline: Long, accent: Long,
        finish: HandFinish = HandFinish.FLAT, stitches: Boolean = false, stroke: Float = 7f
    ) = HandStyle(id, name, c(fill), c(fill), c(shade), c(outline), c(accent), finish, stitches, stroke)

    val all: List<HandStyle> = listOf(
        flat("clasica", "Guante clásico", 0xFFFFFFFF, 0xFFDCE0E9, 0xFF141416, 0xFF141416, stitches = true),
        flat("retro", "Clásica retro", 0xFFFFF5DB, 0xFFEAD9B0, 0xFF22170D, 0xFF22170D),
        flat("moderno", "Cartoon moderno", 0xFFFFFFFF, 0xFFBCD3F7, 0xFF1C2C55, 0xFF2B62D9),
        flat("anime", "Anime", 0xFFFFFFFF, 0xFFD8D2F3, 0xFF26254F, 0xFF4A45A8, stitches = true, stroke = 6f),
        flat("pastel", "Pastel", 0xFFFFD1DE, 0xFFF6A8BF, 0xFF7C2B47, 0xFFE0245E),
        flat("neon", "Neón gamer", 0xFF262238, 0xFF151320, 0xFF2BE4FF, 0xFF2BE4FF, HandFinish.NEON),
        HandStyle("premium", "Degradado premium", c(0xFF74E9FF), c(0xFFB96BFF), c(0xFF4F8FE6), c(0xFF201B6B), c(0xFF1677FF), HandFinish.GLOSS),
        flat("kawaii", "Kawaii", 0xFFFFFDF9, 0xFFFFE0E2, 0xFF3D2222, 0xFFFF5C8A, HandFinish.KAWAII),
        flat("lunares", "Lunares", 0xFFF0303D, 0xFFC21E2B, 0xFF1E0A0C, 0xFFF0303D, HandFinish.DOTS),
        flat("amarillo", "Cartoon colorido", 0xFFFFD324, 0xFFF0AC00, 0xFF241800, 0xFFE9A800),
        flat("comic", "Cómic", 0xFFFFFFFF, 0xFFD5D5DF, 0xFF0B0B10, 0xFFF2B705, HandFinish.COMIC, stroke = 9f),
        flat("pixel", "Pixel art", 0xFFFFFFFF, 0xFFC6CAD6, 0xFF101015, 0xFF101015, HandFinish.PIXEL, stitches = true, stroke = 8f),
        flat("verde", "Dibujos animados", 0xFF90E04F, 0xFF60B22E, 0xFF13320B, 0xFF1F8A2A),
        HandStyle("fantasia", "Fantasía", c(0xFFD3E5FF), c(0xFFC8A4FF), c(0xFFAB90EC), c(0xFF3C2C76), c(0xFFF6B21A), HandFinish.FANTASY),
        flat("metal", "Metálico", 0xFFC9CFDA, 0xFF707888, 0xFF252832, 0xFF252832, HandFinish.METAL),
        flat("roca", "Roca", 0xFFAAA699, 0xFF7B786D, 0xFF3A372D, 0xFF6D6A5E, HandFinish.ROCK)
    )

    fun byId(id: String): HandStyle = all.firstOrNull { it.id == id } ?: all[0]
}
