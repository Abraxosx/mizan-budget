package app.mizan.budget.scan

import androidx.compose.runtime.Immutable
import app.mizan.core.scan.Quad
import app.mizan.core.scan.ScanFilter

/**
 * A photographed page and what is to be done with it. The photo stays as it was taken until the entry is saved, so the corners
 * and the filter can still be changed.
 *
 * [quad] are the corners in the photo as it is stored; [quarters] turns the result clockwise until it stands upright.
 */
@Immutable
data class ScanPage(val file: String, val quad: Quad = Quad.FULL, val quarters: Int = 0, val filter: ScanFilter = ScanFilter.ENHANCE, val finished: Boolean = false) {
    fun turned(by: Int) = copy(quarters = ((quarters + by) % 4 + 4) % 4)

    fun encode(): String = listOf(file, quad.encode(), "$quarters", filter.name, "$finished").joinToString("|")

    companion object {
        /** More than this is a book and not a receipt. */
        const val MAX = 12
        private val NAME = Regex("scan-[a-f0-9-]{36}\\.jpg")

        fun decode(s: String): ScanPage? {
            val p = s.split('|')
            if (p.size != 5 || !NAME.matches(p[0])) return null
            return ScanPage(p[0], Quad.decode(p[1]) ?: return null, p[2].toIntOrNull()?.takeIf { it in 0..3 } ?: return null, ScanFilter.entries.firstOrNull { it.name == p[3] } ?: return null, p[4] == "true")
        }

        fun decodeAll(l: List<String>?): List<ScanPage> = l.orEmpty().mapNotNull(::decode).take(MAX)
    }
}
