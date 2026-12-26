package com.myscanner.app

import kotlin.math.roundToInt

/** Colour filters for photos. Each point is changed on its own, so they are quick and work on any picture. */
object PhotoFilters {

    /** Changes [pixels] (ARGB, row by row) in place. */
    fun apply(pixels: IntArray, width: Int, height: Int, look: PageLook) {
        val recipe = recipes[look] ?: return
        for (y in 0 until height) {
            val down = 2f * y / height - 1f
            for (x in 0 until width) {
                val at = y * width + x
                val pixel = pixels[at]
                var red = (pixel shr 16 and 255) / 255f
                var green = (pixel shr 8 and 255) / 255f
                var blue = (pixel and 255) / 255f

                val light = 0.299f * red + 0.587f * green + 0.114f * blue
                red = light + (red - light) * recipe.colour
                green = light + (green - light) * recipe.colour
                blue = light + (blue - light) * recipe.colour

                // Contrast turns around middle grey, and the lift makes dark parts softer.
                var shade = 1f
                if (recipe.darkEdges > 0f) {
                    val across = 2f * x / width - 1f
                    val far = (across * across + down * down) / 2f
                    shade = 1f - recipe.darkEdges * far * far
                }
                pixels[at] = (255 shl 24) or
                    (level(red * recipe.red, recipe, shade) shl 16) or
                    (level(green * recipe.green, recipe, shade) shl 8) or
                    level(blue * recipe.blue, recipe, shade)
            }
        }
    }

    private fun level(value: Float, recipe: Recipe, shade: Float): Int {
        val contrasted = (value - 0.5f) * recipe.contrast + 0.5f
        val lifted = recipe.lift + contrasted * (1f - recipe.lift)
        return (lifted * shade * 255f).roundToInt().coerceIn(0, 255)
    }

    /** [colour] 1 keeps colours, 0 is grey. The three channels tint the picture. */
    private class Recipe(
        val colour: Float = 1f,
        val contrast: Float = 1f,
        val lift: Float = 0f,
        val red: Float = 1f,
        val green: Float = 1f,
        val blue: Float = 1f,
        val darkEdges: Float = 0f,
    )

    private val recipes = mapOf(
        PageLook.VIVID to Recipe(colour = 1.5f, contrast = 1.12f),
        PageLook.WARM to Recipe(colour = 1.12f, contrast = 1.03f, red = 1.08f, green = 1.01f, blue = 0.84f),
        PageLook.COOL to Recipe(colour = 1.05f, contrast = 1.03f, red = 0.88f, green = 0.99f, blue = 1.12f),
        PageLook.SOFT to Recipe(colour = 0.85f, contrast = 0.84f, lift = 0.12f),
        PageLook.GREY to Recipe(colour = 0f, contrast = 1.1f),
        PageLook.OLD_PHOTO to Recipe(colour = 0.12f, contrast = 0.92f, lift = 0.07f, red = 1.08f, green = 0.93f, blue = 0.7f, darkEdges = 0.35f),
    )
}
