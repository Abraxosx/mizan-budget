package app.mizan.budget.platform

import androidx.metrics.performance.FrameData
import androidx.metrics.performance.JankStats
import java.util.concurrent.atomic.AtomicInteger

/** Counts slow frames on the device. Nothing is logged or sent; tests read the counters. */
object FrameWatch : JankStats.OnFrameListener {
    private val total = AtomicInteger()
    private val slow = AtomicInteger()
    val frames: Int get() = total.get()
    val jankyFrames: Int get() = slow.get()

    override fun onFrame(volatileFrameData: FrameData) {
        total.incrementAndGet()
        if (volatileFrameData.isJank) slow.incrementAndGet()
    }
}
