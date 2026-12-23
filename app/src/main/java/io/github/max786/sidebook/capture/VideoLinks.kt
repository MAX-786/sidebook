package io.github.max786.sidebook.capture

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.VideoSource
import io.github.max786.sidebook.data.formatTime
import io.github.max786.sidebook.data.newId

/** Reads links to videos, and gets back to a video at a certain second. */
object VideoLinks {
    private val address = Regex("""https?://[^\s<>"]+""")
    private val youTubeId = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val vimeo = Regex("""^https?://([a-z]+\.)?vimeo\.com/""")

    /** The first link in a shared text. */
    fun find(text: String): String? = address.find(text)?.value?.trimEnd('.', ',', ')', ';')

    /** The id of a YouTube video, or null when [url] leads somewhere else. */
    fun youTubeId(url: String): String? {
        val rest = url.substringAfter("://", "")
        val host = rest.substringBefore('/').substringBefore('?').lowercase().removePrefix("www.").removePrefix("m.").removePrefix("music.")
        val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        val id = when (host) {
            // Some versions of YouTube write "&t=95s" here without a question mark.
            "youtu.be" -> path.substringBefore('/').substringBefore('&')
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
        val value = query(url, "t") ?: query(url, "start") ?: url.substringAfter("#t=", "").ifEmpty { null }
            ?: Regex("youtu\\.be/[^?]*&t=([^&]+)").find(url)?.groupValues?.get(1) ?: return null
        value.removeSuffix("s").toLongOrNull()?.let { return it * 1000 }
        val parts = Regex("""^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?$""").matchEntire(value)?.groupValues ?: return null
        val (h, m, s) = parts.drop(1).map { it.toLongOrNull() ?: 0 }
        return ((h * 60 + m) * 60 + s) * 1000
    }

    /** The link without a time, and without the part that tells YouTube who shared it. */
    fun clean(url: String): String = youTubeId(url)?.let { "https://www.youtube.com/watch?v=$it" } ?: url

    /** [url] at the given position. Links to sites that have no way to say so are returned unchanged. */
    fun at(url: String, positionMs: Long?): String {
        val seconds = (positionMs ?: startMs(url) ?: 0) / 1000
        return when {
            youTubeId(url) != null -> clean(url) + if (seconds > 0) "&t=${seconds}s" else ""
            vimeo.containsMatchIn(url) -> url.substringBefore('#') + if (seconds > 0) "#t=${seconds}s" else ""
            else -> url
        }
    }

    /** The link to the place in the video that a page is about, a moment before it was captured. */
    fun linkTo(source: VideoSource?, moment: Moment?): String? {
        val title = moment?.title ?: source?.title
        // The page may be about another video than the one the lesson began with.
        val isItsOwn = title == null || (if (source?.title == null) moment?.video == null else source.isNamed(title))
        val url = moment?.url ?: source?.url?.takeIf { isItsOwn } ?: return null
        return at(url, moment?.positionMs?.let(::before))
    }

    /** The picture is taken a little after the interesting part. */
    private fun before(positionMs: Long) = (positionMs - 4_000).coerceAtLeast(0)

    /**
     * Opens the video a page belongs to, a moment before it was captured. Without a link, it goes
     * on in the player if that still has the video, or looks for its name. False when nothing works.
     */
    fun open(context: Context, source: VideoSource?, moment: Moment?): Boolean {
        val app = moment?.app ?: source?.app
        linkTo(source, moment)?.let { url ->
            val link = Intent(Intent.ACTION_VIEW, url.toUri())
            // The app it was playing in may not open links itself.
            return start(context, Intent(link).setPackage(app)) || start(context, link)
        }
        val title = moment?.title ?: source?.title
        if (title == null || app == null) return false
        return goOn(context, app, title, moment?.positionMs?.let(::before)) || lookFor(context, app, title, moment?.positionMs)
    }

    /** Works while the player still has the video open. */
    private fun goOn(context: Context, app: String, title: String, positionMs: Long?): Boolean {
        val video = PlayingVideo.find(context, app)?.takeIf { VideoSource(title = title).isNamed(it.title.orEmpty()) } ?: return false
        if (positionMs != null && !video.seekTo(positionMs)) return false
        if (!start(context, context.packageManager.getLaunchIntentForPackage(app) ?: return false)) return false
        video.play()
        return true
    }

    private fun lookFor(context: Context, app: String, title: String, positionMs: Long?): Boolean {
        val search = Intent(Intent.ACTION_SEARCH).setPackage(app).putExtra(SearchManager.QUERY, title)
        val isFound = (app == YOUTUBE && start(context, search)) ||
            start(context, context.packageManager.getLaunchIntentForPackage(app) ?: return false)
        // The rest has to be done by hand, so say where to.
        if (isFound && positionMs != null) Toast.makeText(context, "This page is from ${formatTime(positionMs)}", Toast.LENGTH_LONG).show()
        return isFound
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        // Without an identifier Android takes a second tap on the same link for the first one, and nothing moves.
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).also { if (it.action == Intent.ACTION_VIEW) it.identifier = newId() })
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private const val YOUTUBE = "com.google.android.youtube"

    private fun query(url: String, name: String): String? =
        url.substringAfter('?', "").substringBefore('#').split('&')
            .firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.ifEmpty { null }
}
