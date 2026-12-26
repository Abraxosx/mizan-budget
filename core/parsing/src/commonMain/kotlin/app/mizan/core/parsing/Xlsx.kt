package app.mizan.core.parsing

sealed interface XlsxCell {
    data class Text(val value: String) : XlsxCell
    /** Plain decimal text, so amounts reach the sheet exactly as stored. */
    data class Number(val value: String) : XlsxCell
}

data class XlsxSheet(val name: String, val rows: List<List<XlsxCell>>)

/** Produces the XML parts of a workbook. The platform only has to zip them. */
object Xlsx {
    fun parts(sheets: List<XlsxSheet>): List<Pair<String, String>> {
        require(sheets.isNotEmpty())
        val names = uniqueNames(sheets.map { it.name })
        val head = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
        val out = ArrayList<Pair<String, String>>()
        out += "[Content_Types].xml" to head +
            """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
            sheets.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } + "</Types>"
        out += "_rels/.rels" to head +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
        out += "xl/workbook.xml" to head +
            """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
            names.mapIndexed { i, n -> """<sheet name="${escape(n)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") + "</sheets></workbook>"
        out += "xl/_rels/workbook.xml.rels" to head +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            sheets.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } +
            """<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""
        out += "xl/styles.xml" to head +
            """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf/></cellStyleXfs><cellXfs count="2"><xf xfId="0"/><xf xfId="0" fontId="1" applyFont="1"/></cellXfs></styleSheet>"""
        sheets.forEachIndexed { i, s -> out += "xl/worksheets/sheet${i + 1}.xml" to head + sheetXml(s) }
        return out
    }

    private fun sheetXml(s: XlsxSheet) = buildString {
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><sheetData>""")
        s.rows.forEachIndexed { r, row ->
            append("<row r=\"${r + 1}\">")
            row.forEachIndexed { c, cell ->
                val ref = column(c) + (r + 1)
                val style = if (r == 0) " s=\"1\"" else ""
                when (cell) {
                    is XlsxCell.Number -> append("<c r=\"$ref\"$style><v>${cell.value}</v></c>")
                    is XlsxCell.Text -> append("<c r=\"$ref\"$style t=\"inlineStr\"><is><t xml:space=\"preserve\">${escape(cell.value)}</t></is></c>")
                }
            }
            append("</row>")
        }
        append("</sheetData></worksheet>")
    }

    internal fun column(index: Int): String {
        var i = index
        var s = ""
        do { s = 'A' + i % 26 + s; i = i / 26 - 1 } while (i >= 0)
        return s
    }

    private operator fun Char.plus(s: String): String = this.toString() + s

    private fun uniqueNames(names: List<String>): List<String> {
        val used = HashSet<String>()
        return names.map { n ->
            val base = n.filter { it !in "[]:*?/\\" }.trim('\'').take(31).ifBlank { "Sheet" }
            var name = base
            var k = 2
            while (!used.add(name.lowercase())) name = base.take(27) + " " + k++
            name
        }
    }

    private fun escape(s: String): String = buildString {
        for (c in s) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c == '"' -> append("&quot;")
            c < ' ' && c != '\n' && c != '\t' && c != '\r' -> Unit
            else -> append(c)
        }
    }
}
