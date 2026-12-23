package io.github.max786.sidebook.capture

import io.github.max786.sidebook.data.Lesson
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.Page
import io.github.max786.sidebook.data.VideoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoLinksTest {
    private val id = "dQw4w9WgXcQ"
    private val clean = "https://www.youtube.com/watch?v=$id"

    @Test
    fun `all ways to write a YouTube link lead to the same video`() {
        val links = listOf(
            "https://youtube.com/watch?v=$id&si=AbCdEf123",
            "https://www.youtube.com/watch?si=x&v=$id",
            "https://youtu.be/$id?si=AbCdEf123",
            "https://youtu.be/$id",
            "https://youtu.be/$id&t=2m47s",
            "https://m.youtube.com/watch?v=$id",
            "https://music.youtube.com/watch?v=$id&list=RD",
            "https://youtube.com/shorts/$id?feature=share",
            "https://www.youtube.com/live/$id?si=x",
            "https://www.youtube-nocookie.com/embed/$id?start=5",
        )
        for (link in links) assertEquals(link, clean, VideoLinks.clean(link))
    }

    @Test
    fun `other links stay as they are`() {
        for (link in listOf("https://youtube.com/playlist?list=PL123", "https://example.com/watch?v=$id")) {
            assertNull(VideoLinks.youTubeId(link))
            assertEquals(link, VideoLinks.clean(link))
            assertEquals(link, VideoLinks.at(link, 95_000))
        }
    }

    @Test
    fun `a time in a link is understood in every form`() {
        assertEquals(264_000L, VideoLinks.startMs("https://youtube.com/watch?v=$id&t=264&si=x"))
        assertEquals(264_000L, VideoLinks.startMs("https://youtu.be/$id?t=264s"))
        assertEquals(95_000L, VideoLinks.startMs("https://youtu.be/$id?t=1m35s"))
        assertEquals(3_723_000L, VideoLinks.startMs("https://youtu.be/$id?t=1h2m3s"))
        assertEquals(167_000L, VideoLinks.startMs("https://youtu.be/$id&t=2m47s"))
        assertEquals(30_000L, VideoLinks.startMs("https://vimeo.com/1#t=30s"))
        assertNull(VideoLinks.startMs("https://youtu.be/$id"))
        assertNull(VideoLinks.startMs("https://youtu.be/$id?t=soon"))
    }

    @Test
    fun `a page opens its own second, not the one of the link`() {
        assertEquals("$clean&t=95s", VideoLinks.at("https://youtu.be/$id?t=10", 95_400))
        assertEquals("$clean&t=10s", VideoLinks.at("https://youtu.be/$id?t=10", null))
        assertEquals(clean, VideoLinks.at("https://youtu.be/$id?t=10", 0))
    }

    @Test
    fun `Vimeo links lead to a second, too`() {
        assertEquals("https://vimeo.com/76979871#t=95s", VideoLinks.at("https://vimeo.com/76979871", 95_400))
        assertEquals("https://player.vimeo.com/video/1#t=95s", VideoLinks.at("https://player.vimeo.com/video/1#t=2s", 95_400))
        assertEquals("https://vimeo.com/76979871", VideoLinks.at("https://vimeo.com/76979871", 0))
    }

    @Test
    fun `a page only links to its own video`() {
        val source = VideoSource(url = clean, title = "Lesson 1")
        assertEquals("$clean&t=56s", VideoLinks.linkTo(source, Moment(60_000, "Lesson 1")))
        assertEquals(clean, VideoLinks.linkTo(source, Moment(2_000, "lesson 1 ")))
        // Lessons can take notes on several videos, and only the first one has a link.
        assertNull(VideoLinks.linkTo(source, Moment(60_000, "Lesson 2")))
        assertNull(VideoLinks.linkTo(null, Moment(60_000, "Lesson 1")))
        // Nobody knows the name that belongs to this link. The name of an advertisement says nothing.
        val nameless = VideoSource(url = clean)
        assertNull(VideoLinks.linkTo(nameless, Moment(60_000, "Lesson 2")))
        assertEquals(clean, VideoLinks.linkTo(nameless, Moment(title = "Buy a new car")))
        assertEquals(clean, VideoLinks.linkTo(nameless, null))
    }

    @Test
    fun `the name of a shared video is what the user sees in the app`() {
        fun name(subject: String?, text: String = "https://youtube.com/watch?v=$id&si=x") = SharedVideo.of(text, subject).title
        assertEquals("Piano Lesson 1", name("Piano Lesson 1"))
        assertEquals("How to play \"Für Elise\"", name("How to play \"Für Elise\""))
        assertEquals("Why \"Clair de Lune\" is hard", name("Why \"Clair de Lune\" is hard"))
        assertEquals("Für Elise, slowly", name("Watch \"Für Elise, slowly\" on YouTube"))
        assertEquals("Für Elise", name("Sieh dir „Für Elise“ auf YouTube an"))
        assertEquals("Prelude in C", name("Prelude in C - YouTube"))
        assertEquals("Prelude in C", name(null, "Prelude in C\nhttps://vimeo.com/76979871"))
        assertNull(name(null))
        assertNull(name("  "))
    }

    @Test
    fun `a text without a link still gives a name`() {
        assertEquals(SharedVideo(null, "Scales in C"), SharedVideo.of("Scales in C", null))
        assertEquals(SharedVideo(null, null), SharedVideo.of(null, null))
    }

    @Test
    fun `sharing a video again finds its lesson, by link or by name`() {
        val byLink = Lesson("1", "n", "My notes", source = VideoSource(url = clean, title = "Lesson 4"))
        val byName = Lesson("2", "n", "From the tab", source = VideoSource(title = "Lesson 5", app = "com.google.android.youtube"))
        val library = Library(lessons = listOf(byLink, byName, Lesson("3", "n", "Without a video")), loaded = true)
        assertEquals(byLink, SharedVideo("https://youtu.be/$id?si=new", "Renamed by its maker").lessonIn(library))
        assertEquals(byName, SharedVideo("https://youtu.be/abcdefghijk", "lesson  5").lessonIn(library))
        assertNull(SharedVideo("https://youtu.be/abcdefghijk", "Lesson 4").lessonIn(library))
        assertNull(SharedVideo(null, null).lessonIn(library))
    }

    @Test
    fun `a lesson with notes on several videos is found by each of them`() {
        fun page(id: String, moment: Moment) = Page(id, moment = moment)
        val own = VideoSource(url = "https://youtu.be/another1234", title = "Lesson 1")
        val one = Lesson(
            "1", "n", "Both hands", source = own,
            pages = listOf(page("a", Moment(1_000, "Lesson 1")), page("b", Moment(1_000, "Lesson 2")), page("c", Moment(url = clean))),
        )
        val library = Library(lessons = listOf(one), loaded = true)
        assertEquals(one, SharedVideo("https://youtu.be/abcdefghijk", "lesson 2").lessonIn(library))
        assertEquals(one, SharedVideo("https://youtu.be/$id?si=new", null).lessonIn(library))
        assertNull("only the same name", SharedVideo("https://youtu.be/abcdefghijk", "Lesson 1").lessonIn(library))
        assertNull(SharedVideo(null, null).lessonIn(library))
    }

    @Test
    fun `a video whose name nobody knows can belong to the lesson that is under way`() {
        fun lesson(source: VideoSource?) = Lesson("a", "piano", "A", source = source)
        val nameless = SharedVideo(null, null)
        val linked = SharedVideo(clean, null)
        assertEquals(true, nameless.canBeIn(lesson(null)))
        assertEquals(true, nameless.canBeIn(lesson(VideoSource(url = clean, title = "Scales"))))
        assertEquals(true, linked.canBeIn(lesson(VideoSource(title = "Scales"))))
        assertEquals("two links are two videos", false, linked.canBeIn(lesson(VideoSource(url = "https://youtu.be/another1234"))))
        assertEquals(false, SharedVideo(clean, "Chords").canBeIn(lesson(VideoSource(title = "Scales"))))
    }
}
