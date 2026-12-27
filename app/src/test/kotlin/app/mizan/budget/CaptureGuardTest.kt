package app.mizan.budget

import android.app.Application
import android.graphics.Rect
import android.os.CancellationSignal
import android.view.ScrollCaptureCallback
import android.view.ScrollCaptureSession
import app.mizan.budget.ui.CaptureGuard
import java.lang.reflect.Proxy
import java.util.function.Consumer
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CaptureGuardTest {
    @Test
    fun aLateRequestIsDroppedAndEverythingElsePassesThrough() {
        val calls = ArrayList<String>()
        val type = ScrollCaptureCallback::class.java
        val inner = Proxy.newProxyInstance(type.classLoader, arrayOf<Class<*>>(type)) { _, method, args ->
            calls += method.name
            if (args.any { it is Rect && it.isEmpty }) throw IllegalStateException("inside")
            null
        } as ScrollCaptureCallback
        val guard = CaptureGuard.guarded(inner)
        val request = type.getMethod("onScrollCaptureImageRequest", ScrollCaptureSession::class.java, CancellationSignal::class.java, Rect::class.java, Consumer::class.java)
        val done = Consumer<Rect> { }

        // Android itself calls it like this, in spite of its own promise that the signal is never missing.
        request.invoke(guard, null, null, Rect(0, 0, 5, 5), done)
        assertEquals(emptyList(), calls)
        request.invoke(guard, null, CancellationSignal(), Rect(0, 0, 5, 5), done)
        guard.onScrollCaptureEnd { }
        assertEquals(listOf("onScrollCaptureImageRequest", "onScrollCaptureEnd"), calls)
        // An error inside stays the error it was.
        assertFailsWith<IllegalStateException> { try { request.invoke(guard, null, CancellationSignal(), Rect(), done) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException } }
    }
}
