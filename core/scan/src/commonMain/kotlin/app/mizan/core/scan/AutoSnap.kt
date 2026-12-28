package app.mizan.core.scan

/**
 * Decides when the camera takes the picture by itself: once the same outline has stood still for a moment. After a picture the
 * paper has to leave or be moved before the next one, so one page is never taken twice.
 */
class AutoSnap(private val hold: Long = 900) {
    /** What the viewfinder draws. [progress] runs from 0 to 1 while the paper stands still. */
    data class Look(val quad: Quad?, val progress: Float, val snap: Boolean)

    private var shown: Quad? = null
    private var since = 0L
    private var lastSeen = 0L
    private var taken: Quad? = null
    private var steps = 0

    fun see(paper: Paper?, now: Long, auto: Boolean): Look {
        val q = paper?.quad?.takeIf { it.area > MIN_AREA }
        if (q == null) {
            // One bad picture between good ones does not count as gone.
            if (now - lastSeen > GONE) { shown = null; steps = 0; if (now - lastSeen > GONE * 2) taken = null }
            return Look(shown, 0f, false)
        }
        val before = shown
        lastSeen = now
        if (before == null || before.distance(q) > STILL) { since = now; steps = 0; shown = q } else { shown = mixed(before, q); steps++ }
        taken?.let { if (it.distance(q) < MOVED) return Look(shown, 0f, false); taken = null }
        if (!auto) return Look(shown, 0f, false)
        val progress = ((now - since) / hold.toFloat()).coerceIn(0f, 1f)
        if (progress < 1f || steps < 4) return Look(shown, minOf(progress, 0.99f), false)
        taken = q; since = now
        return Look(shown, 1f, true)
    }

    /** A picture was taken by hand. */
    fun took() { taken = shown }

    private fun mixed(a: Quad, b: Quad): Quad { val c = a.corners.zip(b.corners) { p, q -> p * 0.6f + q * 0.4f }; return Quad(c[0], c[1], c[2], c[3]) }

    private companion object { const val STILL = 0.035f; const val MOVED = 0.15f; const val MIN_AREA = 0.08f; const val GONE = 400L }
}
