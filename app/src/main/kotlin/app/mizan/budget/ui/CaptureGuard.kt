package app.mizan.budget.ui

import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.CancellationSignal
import android.view.ScrollCaptureCallback
import android.view.ScrollCaptureTarget
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.function.Consumer

/**
 * Stands between Android's scrolling screenshot and Compose. When such a screenshot is cancelled at the wrong moment,
 * Android still asks for one more picture but without the signal that belongs to it, and Compose crashes on that.
 */
class CaptureGuard(context: Context) : FrameLayout(context) {
    @RequiresApi(Build.VERSION_CODES.S)
    override fun dispatchScrollCaptureSearch(localVisibleRect: Rect, windowOffset: Point, targets: Consumer<ScrollCaptureTarget>) =
        super.dispatchScrollCaptureSearch(localVisibleRect, windowOffset) { t ->
            targets.accept(ScrollCaptureTarget(t.containingView, t.localVisibleRect, t.positionInWindow, guarded(t.callback)))
        }

    companion object {
        /** Passes every call on, except those that arrive after the capture was given up. */
        @RequiresApi(Build.VERSION_CODES.S)
        fun guarded(inner: ScrollCaptureCallback): ScrollCaptureCallback {
            val type = ScrollCaptureCallback::class.java
            return Proxy.newProxyInstance(type.classLoader, arrayOf<Class<*>>(type)) { _, method, args ->
                val given = args.orEmpty()
                val signal = method.parameterTypes.indexOf(CancellationSignal::class.java)
                if (signal >= 0 && given[signal] == null) null
                else try { method.invoke(inner, *given) } catch (e: InvocationTargetException) { throw e.targetException }
            } as ScrollCaptureCallback
        }
    }
}

/** Like setContent, inside a [CaptureGuard]. */
fun ComponentActivity.setGuardedContent(content: @Composable () -> Unit) = setContentView(
    CaptureGuard(this).also { it.addView(ComposeView(this).apply { setContent(content) }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) },
    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
)
