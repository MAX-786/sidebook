package io.github.max786.sidebook.ui

import android.net.Uri

/** Something that was opened from outside the app. */
sealed interface Arrival {
    /** Screens on top of the library, the last one in front. [words] are shown to the user there. */
    data class Places(val destinations: List<Destination>, val words: String? = null) : Arrival

    data class Document(val uri: Uri) : Arrival

    companion object {
        /** A page that was just captured, ready to write on. With [clipId], the clip on it. */
        fun captured(lessonId: String, pageId: String?, clipId: String?, words: String?) = Places(
            listOfNotNull(
                LessonDestination(lessonId, pageId, write = true, fromCapture = true),
                if (pageId != null && clipId != null) ClipDestination(lessonId, pageId, clipId, fromCapture = true) else null,
            ),
            words,
        )
    }
}

/**
 * Hands over to the screens what was opened from outside, and keeps it until they are there. Only for the main thread.
 *
 * Android tells an app what to open only after it has shown it the way it was left. So a page that was just
 * captured comes twice: straight from the capture, before the app is brought to the front, and with the intent
 * that does so.
 */
class Arrivals {
    private var receiver: ((Arrival) -> Unit)? = null
    private var waiting: Arrival? = null

    fun send(arrival: Arrival) {
        val receiver = receiver
        if (receiver == null) waiting = arrival else receiver(arrival)
    }

    /** The same, for something that will be sent once more. Without screens there is nothing to prepare. */
    fun sendAhead(arrival: Arrival) {
        receiver?.invoke(arrival)
    }

    fun receive(receiver: (Arrival) -> Unit) {
        this.receiver = receiver
        waiting?.let {
            waiting = null
            receiver(it)
        }
    }

    /** The screens of a closed window can go away after those of a new one have come. Then this changes nothing. */
    fun stopReceiving(receiver: (Arrival) -> Unit) {
        if (this.receiver === receiver) this.receiver = null
    }
}
