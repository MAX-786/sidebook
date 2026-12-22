package io.github.max786.sidebook.export

import java.io.File
import java.io.OutputStream

/**
 * Finishes a PDF that Android has written. Android stores every picture without loss, which makes
 * files ten times as big as they need to be, and it cannot write links.
 *
 * So pictures are first drawn as tiny stand-ins, [STAND_IN_WIDTH] pixels wide and with a height that
 * tells which picture is meant. Here JPEG files take their place, and links are added to the pages.
 */
internal object PdfFinish {
    const val STAND_IN_WIDTH = 3

    /** Height of the stand-in for the first picture. The next one is a pixel higher, and so on. */
    const val STAND_IN_HEIGHT = 1000

    class Jpeg(val file: File, val width: Int, val height: Int)

    /** An area of a page in points, counted from its top left corner, that leads somewhere. */
    class Link(val left: Float, val top: Float, val right: Float, val bottom: Float, val to: Target)

    sealed interface Target {
        data class Web(val url: String) : Target

        /** Another page of the same file, counted from 0. */
        data class Page(val index: Int) : Target
    }

    /**
     * [links] belong to pages, counted from 0. Returns false, with nothing written, when the PDF is not
     * built the way Android has built them so far.
     */
    fun finish(pdf: ByteArray, jpegs: List<Jpeg>, links: Map<Int, List<Link>>, output: OutputStream): Boolean {
        val file = Layout.read(pdf) ?: return false
        if (links.keys.any { it !in file.pages.indices }) return false
        val standIns = file.standIns(jpegs.size) ?: return false
        Writer(pdf, file, output).write(standIns.mapValues { jpegs[it.value] }, links)
        return true
    }

    /** Where everything is in the file: numbered objects one after the other, then a table of their places. */
    private class Layout(private val pdf: ByteArray, val offsets: IntArray, val ends: IntArray, val order: List<Int>, val trailer: String) {
        /** The objects that are pages, in reading order. */
        val pages = ArrayList<Int>()

        fun text(id: Int): String = String(pdf, offsets[id], ends[id] - offsets[id], Charsets.ISO_8859_1)

        /** Of a page, in points. */
        fun height(page: Int): Float =
            Regex("""/MediaBox \[\s*\S+ \S+ \S+ ([0-9.]+)""").find(text(page))?.groupValues?.get(1)?.toFloat() ?: 0f

        private fun head(id: Int): String = String(pdf, offsets[id], minOf(ends[id] - offsets[id], 300), Charsets.ISO_8859_1)

        private fun findPages(): Boolean {
            val root = reference("Root", trailer) ?: return false
            return collect(reference("Pages", text(root)) ?: return false, 0)
        }

        private fun collect(id: Int, depth: Int): Boolean {
            if (id !in offsets.indices || depth > 12) return false
            val text = text(id)
            if ("/Type /Pages" !in text) return pages.add(id)
            val kids = Regex("""/Kids \[([^\]]*)]""").find(text)?.groupValues?.get(1) ?: return false
            return Regex("""(\d+) 0 R""").findAll(kids).all { collect(it.groupValues[1].toInt(), depth + 1) }
        }

        /** Which object stands for which picture. Null unless all [count] are there. */
        fun standIns(count: Int): Map<Int, Int>? {
            val size = Regex("""/Width (\d+)\n/Height (\d+)\n""")
            val found = HashMap<Int, Int>()
            for (id in order) {
                val head = head(id)
                if ("/Subtype /Image" !in head) continue
                val (width, height) = size.find(head)?.destructured ?: continue
                val index = height.toInt() - STAND_IN_HEIGHT
                if (width.toInt() == STAND_IN_WIDTH && index in 0 until count) found[id] = index
            }
            return found.takeIf { it.size == count && it.values.toSet().size == count }
        }

        companion object {
            fun read(pdf: ByteArray): Layout? {
                fun text(from: Int, to: Int) = String(pdf, from, (minOf(to, pdf.size) - from).coerceAtLeast(0), Charsets.ISO_8859_1)
                val tail = text(maxOf(0, pdf.size - 200), pdf.size)
                val table = Regex("""startxref\s+(\d+)\s+%%EOF\s*$""").find(tail)?.groupValues?.get(1)?.toIntOrNull() ?: return null
                if (table >= pdf.size) return null
                val heading = Regex("""xref\n0 (\d+)\n""").matchAt(text(table, table + 40), 0) ?: return null
                val size = heading.groupValues[1].toInt()
                val rows = table + heading.value.length
                val trailerAt = rows + size * ROW
                val trailer = text(trailerAt, pdf.size).substringBefore("startxref")
                if (!trailer.startsWith("trailer\n")) return null
                val offsets = IntArray(size) { if (it == 0) 0 else text(rows + it * ROW, rows + it * ROW + 10).toIntOrNull() ?: return null }
                val order = (1 until size).sortedBy { offsets[it] }
                val ends = IntArray(size)
                order.forEachIndexed { i, id -> ends[id] = if (i + 1 < order.size) offsets[order[i + 1]] else table }
                if (order.any { id -> "$id 0 obj\n".let { text(offsets[id], offsets[id] + it.length) != it } }) return null
                return Layout(pdf, offsets, ends, order, trailer).takeIf { it.findPages() }
            }

            private fun reference(key: String, text: String): Int? =
                Regex("""/$key (\d+) 0 R""").find(text)?.groupValues?.get(1)?.toInt()
        }
    }

    private class Writer(private val pdf: ByteArray, private val file: Layout, private val output: OutputStream) {
        private var position = 0L

        fun write(pictures: Map<Int, Jpeg>, links: Map<Int, List<Link>>) {
            val size = file.offsets.size
            val offsets = LongArray(size + links.values.sumOf { it.size })
            var next = size
            put(pdf, 0, file.offsets[file.order.first()])
            for (id in file.order) {
                offsets[id] = position
                val picture = pictures[id]
                val onPage = links[file.pages.indexOf(id)].orEmpty()
                if (picture != null) {
                    put(
                        "$id 0 obj\n<</Type /XObject\n/Subtype /Image\n/Width ${picture.width}\n/Height ${picture.height}\n" +
                            "/ColorSpace /DeviceRGB\n/BitsPerComponent 8\n/Filter /DCTDecode\n/Length ${picture.file.length()}>> stream\n",
                    )
                    picture.file.inputStream().use { input ->
                        val buffer = ByteArray(1 shl 16)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            put(buffer, 0, count)
                        }
                    }
                    put("\nendstream\nendobj\n")
                } else if (onPage.isNotEmpty()) {
                    val page = file.text(id)
                    val height = file.height(id)
                    put(page.replaceFirst("<<", "<</Annots [${onPage.indices.joinToString(" ") { "${next + it} 0 R" }}]\n"))
                    for (link in onPage) {
                        offsets[next] = position
                        put(
                            "$next 0 obj\n<</Type /Annot\n/Subtype /Link\n/F 4\n/Border [0 0 0]\n" +
                                "/Rect [${link.left} ${height - link.bottom} ${link.right} ${height - link.top}]\n${action(link.to)}>>\nendobj\n",
                        )
                        next++
                    }
                } else {
                    put(pdf, file.offsets[id], file.ends[id])
                }
            }
            val table = position
            put("xref\n0 $next\n0000000000 65535 f \n")
            for (id in 1 until next) put(offsets[id].toString().padStart(10, '0') + " 00000 n \n")
            put(file.trailer.replaceFirst(Regex("""/Size \d+"""), "/Size $next") + "startxref\n$table\n%%EOF\n")
        }

        private fun action(target: Target): String = when (target) {
            // To the top of the page. Android itself only follows links that are written like this.
            is Target.Page -> file.pages[target.index].let { "/A <</Type /Action\n/S /GoTo\n/D [$it 0 R /XYZ 0 ${file.height(it)} 0]>>" }
            is Target.Web -> "/A <</Type /Action\n/S /URI\n/URI (${escaped(target.url)})>>"
        }

        /** Only plain ASCII is allowed in a link, and brackets end it. */
        private fun escaped(url: String): String = url.toByteArray().joinToString("") { byte ->
            val code = byte.toInt() and 0xFF
            when {
                code <= 0x20 || code >= 0x7F -> "%%%02X".format(code)
                code.toChar() in "()\\" -> "\\${code.toChar()}"
                else -> code.toChar().toString()
            }
        }

        private fun put(text: String) = text.toByteArray(Charsets.ISO_8859_1).let { put(it, 0, it.size) }

        private fun put(bytes: ByteArray, from: Int, to: Int) {
            output.write(bytes, from, to - from)
            position += to - from
        }
    }

    /** Length of a line in the table of places. */
    private const val ROW = 20
}
