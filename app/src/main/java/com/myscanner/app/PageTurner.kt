package com.myscanner.app

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Finds out which way up a page is, by trying to read it in each direction. The text is only used for this and is not
 * kept. Reading happens on the device, with no key or account.
 */
class PageTurner {

    /** How many quarter turns to the right make the page upright. 0 when it is upright already or cannot be read. */
    fun quarterTurns(page: Bitmap): Int = runCatching {
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        reader.use {
            val scores = FloatArray(4)
            for (turn in 0..3) {
                val text = Tasks.await(reader.process(InputImage.fromBitmap(page, turn * 90)), 10, TimeUnit.SECONDS)
                scores[turn] = text.textBlocks.flatMap { it.lines }
                    .filter { abs(it.angle) < 30f }
                    .flatMap { it.elements }
                    .filter { it.text.length >= 2 }
                    .sumOf { (it.text.length * it.confidence).toDouble() }.toFloat()
                // Most pages are upright, and then one look is enough.
                if (turn == 0 && scores[0] >= CLEARLY_READABLE) return@use 0
            }
            bestTurn(scores)
        }
    }.getOrDefault(0)

    companion object {
        private const val CLEARLY_READABLE = 40f
        private const val ENOUGH_TEXT = 8f

        /** Turns only when another direction reads much better, so a page without clear text is left alone. */
        fun bestTurn(scores: FloatArray): Int {
            val best = scores.indices.maxBy { scores[it] }
            return if (scores[best] >= ENOUGH_TEXT && scores[best] > scores[0] * 1.5f) best else 0
        }
    }
}
