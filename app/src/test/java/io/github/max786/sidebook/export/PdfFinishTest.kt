package io.github.max786.sidebook.export

import io.github.max786.sidebook.export.PdfFinish.Jpeg
import io.github.max786.sidebook.export.PdfFinish.Link
import io.github.max786.sidebook.export.PdfFinish.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

/** The PDFs here are built like those that Android 10 to 17 write. A test on a device makes sure of that. */
class PdfFinishTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val latin = Charsets.ISO_8859_1

    private fun image(height: Int) = "<</Type /XObject\n/Subtype /Image\n/Width 3\n/Height $height\n/ColorSpace /DeviceRGB\n" +
        "/BitsPerComponent 8\n/Filter /FlateDecode\n/Length 6>> stream\nabc123\nendstream"

    private fun page(width: Int, height: Int, parent: Int) =
        "<</Type /Page\n/Resources <</ProcSet [/PDF /Text]>>\n/MediaBox [0 0 $width $height]\n/Contents 6 0 R\n/Tabs /S\n/Parent $parent 0 R>>"

    /** Pages 1 and 2 share a node of the tree, page 3 has its own. They are not in this order in the file. */
    private val objects = linkedMapOf(
        1 to "<</Producer (Skia/PDF m142)>>",
        5 to image(1001),
        4 to image(1000),
        6 to "<</Filter /FlateDecode\n/Length 4>> stream\n\u00ff\u00fe\u0000\u0001\nendstream",
        7 to page(595, 842, 10),
        2 to page(842, 595, 9),
        3 to page(842, 595, 9),
        9 to "<</Type /Pages\n/Count 2\n/Kids [2 0 R 3 0 R]\n/Parent 11 0 R>>",
        10 to "<</Type /Pages\n/Count 1\n/Kids [7 0 R]\n/Parent 11 0 R>>",
        11 to "<</Type /Pages\n/Count 3\n/Kids [9 0 R 10 0 R]>>",
        8 to "<</Type /Catalog\n/Pages 11 0 R>>",
    )

    private fun pdf(objects: Map<Int, String> = this.objects): ByteArray {
        val text = StringBuilder("%PDF-1.4\n%\u00d3\u00eb\u00e9\u00e1\n")
        val places = HashMap<Int, Int>()
        for ((id, body) in objects) {
            places[id] = text.length
            text.append("$id 0 obj\n$body\nendobj\n")
        }
        val table = text.length
        text.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (id in 1..objects.size) text.append(places.getValue(id).toString().padStart(10, '0') + " 00000 n \n")
        text.append("trailer\n<</Size ${objects.size + 1}\n/Root 8 0 R\n/Info 1 0 R>>\nstartxref\n$table\n%%EOF\n")
        return text.toString().toByteArray(latin)
    }

    private fun jpeg(name: String, width: Int, height: Int) = Jpeg(folder.newFile(name).apply { writeText("picture $name") }, width, height)

    private val jpegs by lazy { listOf(jpeg("a", 1800, 1125), jpeg("b", 640, 480)) }

    private fun finish(pdf: ByteArray, jpegs: List<Jpeg> = this.jpegs, links: Map<Int, List<Link>> = emptyMap()): String? {
        val output = ByteArrayOutputStream()
        val isDone = PdfFinish.finish(pdf, jpegs, links, output)
        if (!isDone) assertEquals("written although it did not work", 0, output.size())
        return output.toString("ISO-8859-1").takeIf { isDone }
    }

    /** Every object, read the way a PDF reader finds it: through the table at the end. */
    private fun read(pdf: String): Map<Int, String> {
        val table = Regex("startxref\n(\\d+)\n%%EOF\n$").find(pdf)!!.groupValues[1].toInt()
        val (heading, count) = Regex("xref\n0 (\\d+)\n").matchAt(pdf, table)!!.groupValues
        assertTrue("/Size $count\n" in pdf.substring(table))
        return (1 until count.toInt()).associateWith { id ->
            val row = pdf.substring(table + heading.length + id * 20, table + heading.length + id * 20 + 20)
            assertTrue(row, Regex("\\d{10} 00000 n \n").matches(row))
            val start = "$id 0 obj\n"
            val at = row.take(10).toInt()
            assertTrue("object $id", pdf.startsWith(start, at))
            pdf.substring(at + start.length, pdf.indexOf("\nendobj\n", at))
        }
    }

    @Test
    fun `pictures take the place of their stand-ins, and nothing else changes`() {
        val done = read(finish(pdf())!!)
        assertEquals(objects.keys, done.keys)
        assertEquals(
            "<</Type /XObject\n/Subtype /Image\n/Width 1800\n/Height 1125\n/ColorSpace /DeviceRGB\n/BitsPerComponent 8\n" +
                "/Filter /DCTDecode\n/Length 9>> stream\npicture a\nendstream",
            done[4],
        )
        assertTrue(done.getValue(5).endsWith("/Width 640\n/Height 480\n/ColorSpace /DeviceRGB\n/BitsPerComponent 8\n/Filter /DCTDecode\n/Length 9>> stream\npicture b\nendstream"))
        for (id in objects.keys - setOf(4, 5)) assertEquals("object $id", objects[id], done[id])
    }

    @Test
    fun `links end up on the right page, at the right place`() {
        val web = Link(28f, 569f, 92f, 589f, Target.Web("https://youtu.be/a(b)?t=5s&q=é x"))
        val inside = Link(56f, 130f, 539f, 153f, Target.Page(1))
        val done = read(finish(pdf(), links = mapOf(0 to listOf(web), 2 to listOf(inside, web)))!!)
        assertEquals(14, done.size)
        assertTrue(done.getValue(2).startsWith("<</Annots [12 0 R]\n/Type /Page\n") || done.getValue(2).startsWith("<</Annots [14 0 R]\n/Type /Page\n"))
        assertEquals(objects[3], done[3])
        fun linksOf(page: Int) = Regex("(\\d+) 0 R").findAll(done.getValue(page).substringBefore("]")).map { done.getValue(it.groupValues[1].toInt()) }.toList()
        // Counted from below, on a page that is 595 high.
        val first = linksOf(2).single()
        assertTrue(first, "/Rect [28.0 6.0 92.0 26.0]" in first)
        assertTrue(first, "/URI (https://youtu.be/a\\(b\\)?t=5s&q=%C3%A9%20x)" in first)
        // This page is 842 high. It leads to the second page, which is object 3.
        val (toPage, toWeb) = linksOf(7)
        assertTrue(toPage, "/Rect [56.0 689.0 539.0 712.0]\n/A <</Type /Action\n/S /GoTo\n/D [3 0 R /XYZ 0 595.0 0]>>" in toPage)
        assertTrue(toWeb, "/Rect [28.0 253.0 92.0 273.0]" in toWeb)
    }

    @Test
    fun `a file that is built in another way is left alone`() {
        assertFalse(PdfFinish.finish(ByteArray(0), emptyList(), emptyMap(), ByteArrayOutputStream()))
        val good = pdf()
        assertEquals("cut off", null, finish(good.copyOf(good.size - 30)))
        assertEquals("no picture for it", null, finish(good, jpegs + jpeg("c", 1, 1)))
        assertEquals("no such page", null, finish(good, links = mapOf(3 to listOf(Link(0f, 0f, 1f, 1f, Target.Page(0))))))
        assertEquals("the table is wrong", null, finish(String(good, latin).replaceFirst("%PDF-1.4\n", "%PDF-1.4\n\n").toByteArray(latin)))
        assertEquals("the pages are missing", null, finish(pdf(LinkedHashMap(objects).apply { this[8] = "<</Type /Catalog>>" })))
    }
}
