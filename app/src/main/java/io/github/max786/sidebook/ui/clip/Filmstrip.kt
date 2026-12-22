package io.github.max786.sidebook.ui.clip

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.max786.sidebook.data.Clip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Small pictures along the clip. Until they are read, the still of the clip fills their places. */
@Composable
internal fun Filmstrip(file: File, clip: Clip, poster: ImageBitmap?, cells: Int, modifier: Modifier = Modifier) {
    val pictures by produceState(List<ImageBitmap?>(cells) { null }, file, cells) {
        val read = arrayOfNulls<ImageBitmap>(cells)
        readFrames(file, clip, cells) { index, bitmap ->
            read[index] = bitmap.asImageBitmap()
            value = read.toList()
        }
    }
    Canvas(modifier) {
        val width = size.width / cells
        for (i in 0 until cells) {
            val picture = pictures.getOrNull(i) ?: poster
            val cell = Rect(i * width, 0f, (i + 1) * width, size.height)
            if (picture != null) drawCropped(picture, cell) else drawRect(Color(0xFF2A2E32), cell.topLeft, cell.size)
        }
    }
}

private fun DrawScope.drawCropped(picture: ImageBitmap, cell: Rect) {
    val scale = max(cell.width / picture.width, cell.height / picture.height)
    val width = picture.width * scale
    val height = picture.height * scale
    clipRect(cell.left, cell.top, cell.right, cell.bottom) {
        drawImage(
            picture,
            dstOffset = IntOffset((cell.center.x - width / 2).roundToInt(), (cell.center.y - height / 2).roundToInt()),
            dstSize = IntSize(width.roundToInt(), height.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }
}

private suspend fun readFrames(file: File, clip: Clip, count: Int, onFrame: suspend (Int, Bitmap) -> Unit) {
    val scale = FRAME_HEIGHT / clip.videoHeight.toFloat()
    val width = (clip.videoWidth * scale).roundToInt().coerceAtLeast(2)
    val retriever = MediaMetadataRetriever()
    try {
        withContext(Dispatchers.IO) { retriever.setDataSource(file.path) }
        for (i in 0 until count) {
            val at = clip.durationMs * 1000L * i / count
            val frame = withContext(Dispatchers.IO) {
                ensureActive()
                retriever.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, FRAME_HEIGHT)
            }
            if (frame != null) onFrame(i, frame)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: RuntimeException) {
        // The still of the clip stays in place of its frames.
        Log.w("Sidebook", "Could not read frames of ${file.name}", failure)
    } finally {
        retriever.release()
    }
}

private const val FRAME_HEIGHT = 144
