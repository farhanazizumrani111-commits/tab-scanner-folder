package com.myscanner.app

/** Decides when Automatic takes the photo: once the same sheet has been held still for a moment. */
class SteadyWatch(private val opened: Long, private val lastTaken: Corners?) {
    private var last: Corners? = null
    private var lastSeen = 0L
    private var since = 0L

    /** After a photo the old page is often still lying there. It has to move first, or some time has to pass. */
    private var armed = lastTaken == null

    /** From 0, just seen, to 1, take the photo now. */
    fun update(corners: Corners?, now: Long): Float {
        if (corners == null) {
            if (now - lastSeen > 300) {
                last = null
                if (now - opened > 700) armed = true
            }
            return 0f
        }
        lastSeen = now
        if (!armed && (corners.distanceTo(lastTaken!!) > 0.07f || now - opened > 4_000)) armed = true
        val before = last
        last = corners
        if (before == null || !armed || now - opened < 500 || corners.distanceTo(before) > 0.02f) {
            since = now
            return 0f
        }
        return ((now - since) / HOLD_FOR).coerceIn(0f, 1f)
    }

    private companion object {
        const val HOLD_FOR = 650f
    }
}
