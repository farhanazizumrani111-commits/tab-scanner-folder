package com.myscanner.app

/**
 * Follows the sheet in the live picture and decides when Automatic takes the photo. Nobody has to freeze for it: a
 * missed frame, a corner that jumps or a trembling hand only slows it down a little and never starts it again.
 */
class SteadyWatch(private val opened: Long, private val lastTaken: Corners?) {
    /** Where the sheet is, without the trembling of single frames. */
    var sheet: Corners? = null
        private set

    private var firstSeen = 0L
    private var lastSeen = 0L
    private var lastFrame = opened
    private var progress = 0f

    /** After a photo the old page is often still lying there. It has to move first, or some time has to pass. */
    private var armed = lastTaken == null

    /**
     * [turning] is how fast the device itself turns, in radians a second. Gives 0 when the sheet was just seen, up to 1,
     * which means: take the photo now.
     */
    fun update(corners: Corners?, now: Long, turning: Float = 0f): Float {
        val passed = (now - lastFrame).coerceIn(0, 150)
        lastFrame = now
        if (corners == null) {
            if (now - lastSeen > 450) {
                sheet = null
                progress = 0f
                if (now - opened > 700) armed = true
            }
            return progress
        }
        lastSeen = now
        val before = sheet
        if (before == null) {
            sheet = corners
            firstSeen = now
            return progress
        }
        // When only one corner is read wrongly, the others still say where the sheet is.
        val moved = corners.points.zip(before.points) { a, b -> a.distanceTo(b) }.sorted()[1]
        sheet = if (moved > 0.15f) corners else before.towards(corners, if (moved > 0.03f) 0.6f else 0.35f)

        if (!armed && (corners.distanceTo(lastTaken!!) > 0.07f || now - opened > 2_500)) armed = true
        if (!armed || now - opened < 400) return 0f
        if (!corners.complete) {
            progress = 0f
            return 0f
        }
        // Whoever has been pointing at the sheet for a while wants the photo, even with an unsteady hand.
        val patience = if (now - firstSeen > 1_500) 2.5f else 1f
        val calm = moved < 0.04f * patience && turning < 0.18f * patience
        progress = (progress + if (calm) passed / HOLD_FOR else -passed / (2 * HOLD_FOR)).coerceIn(0f, 1f)
        return progress
    }

    private companion object {
        const val HOLD_FOR = 350f
    }
}
