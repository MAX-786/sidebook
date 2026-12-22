package io.github.max786.sidebook.ink

import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.ink.brush.InputToolType
import androidx.ink.storage.encode
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Ink is computed by native code, so this needs a device. */
@RunWith(AndroidJUnit4::class)
class InkTest {
    private val blue = Color.rgb(20, 60, 160)

    private fun line(from: Offset, to: Offset, tool: InkTool = InkTool.Pen, size: Float = 3f, points: Int = 20): InkStroke {
        val inputs = MutableStrokeInputBatch()
        repeat(points) { i ->
            val t = i / (points - 1f)
            val at = Offset(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
            inputs.add(InputToolType.STYLUS, at.x, at.y, elapsedTimeMillis = i * 8L, pressure = 0.3f + 0.5f * t)
        }
        return InkStroke(tool, Stroke(tool.brush(blue, size), inputs.toImmutable()))
    }

    private fun written(layers: InkLayers) = ByteArrayOutputStream().also { InkCodec.write(it, layers) }.toByteArray()

    @Test
    fun ink_looks_the_same_after_it_was_saved() {
        val pen = line(Offset(50f, 60f), Offset(400f, 90f))
        val marker = line(Offset(40f, 200f), Offset(500f, 200f), InkTool.Highlighter, size = 14f)
        val read = InkCodec.read(written(mapOf(PAGE_LAYER to listOf(pen, marker), "a mark" to emptyList())).inputStream())
        assertEquals(setOf(PAGE_LAYER, "a mark"), read.keys)
        assertEquals(emptyList<InkStroke>(), read["a mark"])
        val (penAgain, markerAgain) = read.getValue(PAGE_LAYER)
        for ((before, after) in listOf(pen to penAgain, marker to markerAgain)) {
            assertEquals(before.tool, after.tool)
            assertEquals(before.color, after.color)
            assertEquals(before.size, after.size, 0f)
            assertEquals(before.stroke.inputs.size, after.stroke.inputs.size)
            assertEquals(before.bounds.left, after.bounds.left, 0.1f)
            assertEquals(before.bounds.right, after.bounds.right, 0.1f)
            assertEquals(before.stroke.inputs[10].pressure, after.stroke.inputs[10].pressure, 0.01f)
        }
    }

    @Test
    fun a_damaged_file_is_noticed() {
        val good = written(mapOf(PAGE_LAYER to listOf(line(Offset(50f, 60f), Offset(400f, 90f)))))
        assertThrows(IOException::class.java) { InkCodec.read("something else".byteInputStream()) }
        assertThrows(IOException::class.java) { InkCodec.read(good.copyOf(good.size / 2).inputStream()) }
        assertThrows(IOException::class.java) { InkCodec.read(good.copyOf().also { it[7] = 99 }.inputStream()) }
    }

    @Test
    fun ink_that_cannot_be_used_is_noticed() {
        fun file(size: Float, input: ByteArray) = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).run {
                // As InkCodec writes it: what it is, its version, and one layer with one stroke.
                listOf(0x5342494B, 1, 1).forEach(::writeInt)
                writeUTF(PAGE_LAYER)
                writeInt(1)
                writeByte(InkTool.Pen.code)
                writeInt(blue)
                writeFloat(size)
                writeInt(input.size)
                write(input)
            }
        }.toByteArray()
        val input = ByteArrayOutputStream().also { line(Offset(50f, 60f), Offset(400f, 90f)).stroke.inputs.encode(it) }.toByteArray()
        assertEquals(1, InkCodec.read(file(3f, input).inputStream()).getValue(PAGE_LAYER).size)
        assertThrows(IOException::class.java) { InkCodec.read(file(3f, "not the way of a pen".toByteArray()).inputStream()) }
        assertThrows(IOException::class.java) { InkCodec.read(file(0f, input).inputStream()) }
    }

    @Test
    fun the_eraser_cuts_a_line_in_two() {
        val line = line(Offset(100f, 100f), Offset(500f, 100f))
        val (left, right) = line.erasePart(Offset(300f, 60f), Offset(300f, 140f), radius = 10f).sortedBy { it.bounds.left }
        assertTrue("${left.bounds}", left.bounds.right in 280f..291f)
        assertTrue("${right.bounds}", right.bounds.left in 309f..320f)
        assertEquals(100f, left.bounds.left, 2f)
        assertEquals(500f, right.bounds.right, 2f)
        assertEquals(line.color, right.color)
    }

    @Test
    fun the_eraser_takes_only_what_it_touches() {
        val line = line(Offset(100f, 100f), Offset(500f, 100f))
        assertEquals(listOf(line), line.erasePart(Offset(300f, 130f), Offset(400f, 130f), radius = 10f))
        assertEquals(1, line.erasePart(Offset(100f, 90f), Offset(100f, 110f), radius = 12f).size)
        assertEquals(0, line.erasePart(Offset(90f, 100f), Offset(510f, 100f), radius = 12f).size)
        assertTrue(line.isTouchedBy(Offset(200f, 0f), Offset(200f, 300f), radius = 1f))
        assertFalse(line.isTouchedBy(Offset(200f, 0f), Offset(200f, 60f), radius = 1f))
    }

    @Test
    fun the_eraser_works_in_every_direction() {
        val dot = line(Offset(200f, 200f), Offset(201f, 200f), points = 2)
        for (degrees in 0 until 360 step 15) {
            val angle = degrees * PI.toFloat() / 180
            val ahead = Offset(cos(angle), sin(angle))
            val aside = Offset(-ahead.y, ahead.x)
            val middle = Offset(200f, 200f)
            assertTrue("over the ink, $degrees degrees", dot.isTouchedBy(middle - ahead * 90f, middle + ahead * 90f, radius = 6f))
            assertFalse("beside the ink, $degrees degrees", dot.isTouchedBy(middle - ahead * 90f + aside * 14f, middle + ahead * 90f + aside * 14f, radius = 6f))
            assertFalse("before the ink, $degrees degrees", dot.isTouchedBy(middle - ahead * 90f, middle - ahead * 20f, radius = 6f))
        }
    }

    @Test
    fun a_loop_selects_what_is_mostly_inside() {
        val loop = listOf(Offset(0f, 0f), Offset(300f, 0f), Offset(300f, 200f), Offset(0f, 200f))
        val around = loop.bounds()
        assertTrue(line(Offset(50f, 100f), Offset(250f, 100f)).isInside(loop, around))
        assertTrue(line(Offset(150f, 100f), Offset(350f, 100f)).isInside(loop, around))
        assertFalse(line(Offset(250f, 100f), Offset(600f, 100f)).isInside(loop, around))
        assertFalse(line(Offset(400f, 100f), Offset(600f, 100f)).isInside(loop, around))
    }

    @Test
    fun moving_and_scaling_keeps_the_shape() {
        val before = line(Offset(100f, 100f), Offset(200f, 150f))
        val after = before.transformed(scale = 2f, dx = 10f, dy = -20f)
        val expected = Rect(before.bounds.left * 2 + 10, before.bounds.top * 2 - 20, before.bounds.right * 2 + 10, before.bounds.bottom * 2 - 20)
        assertEquals(6f, after.size, 0f)
        assertEquals(expected.left, after.bounds.left, 1f)
        assertEquals(expected.top, after.bounds.top, 1f)
        assertEquals(expected.right, after.bounds.right, 1f)
        assertEquals(expected.bottom, after.bounds.bottom, 1f)
        assertEquals(Color.RED, after.recolored(Color.RED).color)
    }

    @Test
    fun a_line_can_be_made_smaller_again_and_again() {
        var line = line(Offset(100f, 100f), Offset(500f, 100f))
        repeat(4) { line = line.transformed(scale = 0.15f, dx = 0f, dy = 0f) }
        assertEquals(3f * 0.15f.pow(4), line.size, 0.0001f)
    }
}
