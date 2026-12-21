package io.github.max786.sidebook.capture

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.VideoSource

/** Reads links to videos, and builds links that open a video at a certain second. */
object VideoLinks {
    private val address = Regex("""https?://[^\s<>"]+""")
    private val youTubeId = Regex("""^[A-Za-z0-9_-]{11}$""")

    /** The first link in a shared text. */
    fun find(text: String): String? = address.find(text)?.value?.trimEnd('.', ',', ')', ';')

    /** The id of a YouTube video, or null when [url] leads somewhere else. */
    fun youTubeId(url: String): String? {
        val rest = url.substringAfter("://", "")
        val host = rest.substringBefore('/').substringBefore('?').lowercase().removePrefix("www.").removePrefix("m.").removePrefix("music.")
        val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        val id = when (host) {
            "youtu.be" -> path.substringBefore('/')
            "youtube.com", "youtube-nocookie.com" -> when {
                path == "watch" -> query(url, "v")
                path.startsWith("shorts/") || path.startsWith("live/") || path.startsWith("embed/") -> path.split('/')[1]
                else -> null
            }
            else -> null
        }
        return id?.takeIf(youTubeId::matches)
    }

    /** The second a shared link points to, from "t=95", "t=1m35s" or "start=95". */
    fun startMs(url: String): Long? {
        val value = query(url, "t") ?: query(url, "start") ?: url.substringAfter("#t=", "").ifEmpty { null } ?: return null
        value.removeSuffix("s").toLongOrNull()?.let { return it * 1000 }
        val parts = Regex("""^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?$""").matchEntire(value)?.groupValues ?: return null
        val (h, m, s) = parts.drop(1).map { it.toLongOrNull() ?: 0 }
        return ((h * 60 + m) * 60 + s) * 1000
    }

    /** [url] at the given position. Links to other sites are returned unchanged. */
    fun at(url: String, positionMs: Long?): String {
        val id = youTubeId(url) ?: return url
        val seconds = (positionMs ?: startMs(url) ?: 0) / 1000
        return "https://www.youtube.com/watch?v=$id" + if (seconds > 0) "&t=${seconds}s" else ""
    }

    /** Opens the video a page belongs to, a moment before it was captured. False without a link. */
    fun open(context: Context, source: VideoSource?, moment: Moment?): Boolean {
        val url = moment?.url ?: source?.url ?: return false
        // The picture is taken a little after the interesting part.
        val position = moment?.positionMs?.let { (it - 4_000).coerceAtLeast(0) }
        val intent = Intent(Intent.ACTION_VIEW, at(url, position).toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val app = moment?.app ?: source?.app
        return try {
            context.startActivity(Intent(intent).setPackage(app))
            true
        } catch (_: ActivityNotFoundException) {
            // The app it was playing in does not open this link itself.
            try {
                context.startActivity(intent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }

    private fun query(url: String, name: String): String? =
        url.substringAfter('?', "").substringBefore('#').split('&')
            .firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.ifEmpty { null }
}
