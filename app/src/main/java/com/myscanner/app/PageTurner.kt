package com.myscanner.app

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Finds out which way up a page is, from the direction its text runs in. The text is only used for this and is not
 * kept. Reading happens on the device, with no key or account.
 */
class PageTurner {

    /** How many quarter turns to the right make the page upright. 0 when it is upright already or cannot be read. */
    fun quarterTurns(page: Bitmap): Int = runCatching {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { reader ->
            // The reader finds text in every direction at once and reports the angle of each line.
            val text = Tasks.await(reader.process(InputImage.fromBitmap(page, 0)), 15, TimeUnit.SECONDS)
            val scores = FloatArray(4)
            for (line in text.textBlocks.flatMap { it.lines }) {
                if (line.text.length >= 3) scores[turnsFor(line.angle)] += line.text.length * line.confidence
            }
            bestTurn(scores)
        }
    }.getOrDefault(0)

    companion object {
        private const val ENOUGH_TEXT = 8f

        /** The turns that make a line upright when it runs at [angle] degrees, measured to the right. */
        fun turnsFor(angle: Float): Int = Math.floorMod(-(angle / 90f).roundToInt(), 4)

        /** Turns only when clearly more text agrees on it, so a page without clear text is left alone. */
        fun bestTurn(scores: FloatArray): Int {
            val best = scores.indices.maxBy { scores[it] }
            return if (scores[best] >= ENOUGH_TEXT && scores[best] > scores[0] * 1.5f) best else 0
        }
    }
}
