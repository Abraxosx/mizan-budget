package app.mizan.budget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.mizan.budget.data.MizanDatabase
import java.io.File
import kotlin.test.assertTrue

fun testContext(): Context = ApplicationProvider.getApplicationContext()

fun inMemoryDatabase(): MizanDatabase = Room.inMemoryDatabaseBuilder(testContext(), MizanDatabase::class.java).build()

/** Saves what is on screen to build/screenshots and fails when the picture is blank. */
fun ComposeTestRule.saveScreenshot(name: String): Bitmap {
    waitForIdle()
    val roots = onAllNodes(isRoot()).fetchSemanticsNodes()
    val captured = if (roots.size == 1) runCatching { onRoot().captureToImage().asAndroidBitmap() }.getOrNull() else null
    // A sheet has a window of its own, which captureToImage() on the root would miss.
    val bitmap = captured ?: (roots.last().root as ViewRootForTest).view.let { view ->
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { target -> runOnUiThread { view.draw(Canvas(target)) } }
    }
    val file = File("build/screenshots/$name.png")
    file.parentFile?.mkdirs()
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    assertTrue(pixels.toHashSet().size > 8, "$name is blank")
    return bitmap
}
