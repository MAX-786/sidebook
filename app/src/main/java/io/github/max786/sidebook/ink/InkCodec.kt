package io.github.max786.sidebook.ink

import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Ink of one page or one clip. A page has a single layer, [PAGE_LAYER]. A clip has one layer for
 * each of its marks, named after the mark.
 */
typealias InkLayers = Map<String, List<InkStroke>>

const val PAGE_LAYER = ""

/**
 * The ink file format:
 *
 * ```
 * int     magic "SBIK"
 * int     version
 * int     number of layers
 *   utf     layer name
 *   int     number of strokes
 *     byte    tool code
 *     int     colour, ARGB
 *     float   size in points
 *     int     length of the pen input
 *     bytes   pen input, as written by androidx.ink StrokeInputBatch.encode
 * ```
 */
object InkCodec {
    private const val MAGIC = 0x5342494B
    private const val VERSION = 1
    private const val MAX_STROKE_BYTES = 16 * 1024 * 1024

    fun write(output: OutputStream, layers: InkLayers) {
        val out = DataOutputStream(output)
        out.writeInt(MAGIC)
        out.writeInt(VERSION)
        out.writeInt(layers.size)
        val buffer = ByteArrayOutputStream()
        for ((name, strokes) in layers) {
            out.writeUTF(name)
            out.writeInt(strokes.size)
            for (ink in strokes) {
                out.writeByte(ink.tool.code)
                out.writeInt(ink.color)
                out.writeFloat(ink.size)
                buffer.reset()
                ink.stroke.inputs.encode(buffer)
                out.writeInt(buffer.size())
                buffer.writeTo(out)
            }
        }
        out.flush()
    }

    fun read(input: InputStream): InkLayers {
        val data = DataInputStream(input)
        if (data.readInt() != MAGIC) throw IOException("Not an ink file")
        val version = data.readInt()
        if (version > VERSION) throw IOException("Ink file version $version is newer than this app")
        return buildMap {
            repeat(data.readInt()) {
                val name = data.readUTF()
                val count = data.readInt()
                val strokes = ArrayList<InkStroke>(count.coerceIn(0, 4096))
                repeat(count) {
                    val tool = InkTool.of(data.readUnsignedByte())
                    val color = data.readInt()
                    val size = data.readFloat()
                    val length = data.readInt()
                    if (length !in 0..MAX_STROKE_BYTES) throw IOException("Damaged ink file")
                    val bytes = ByteArray(length)
                    data.readFully(bytes)
                    // A tool this version does not know is skipped, the rest of the page stays readable.
                    if (tool != null) strokes += decode(tool, color, size, bytes)
                }
                put(name, strokes)
            }
        }
    }

    private fun decode(tool: InkTool, color: Int, size: Float, bytes: ByteArray): InkStroke = try {
        InkStroke(tool, Stroke(tool.brush(color, size), StrokeInputBatch.decode(ByteArrayInputStream(bytes))))
    } catch (failure: RuntimeException) {
        // This is how the ink library refuses what it cannot use.
        throw IOException("Damaged ink file", failure)
    }
}
