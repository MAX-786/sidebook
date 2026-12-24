package io.github.max786.sidebook.update

import io.github.max786.sidebook.data.Clip
import io.github.max786.sidebook.data.Library
import io.github.max786.sidebook.data.Picture
import io.github.max786.sidebook.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Asks for support, but only somebody who has had something from the app: after two weeks and [ENOUGH] captures. After
 * that it is quiet for months, and for good when the user says so.
 */
class SupportAsk(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    /** How many pages have something from a video. Waits until the notes are read. */
    private val captures: suspend () -> Int,
) {
    private val asking = MutableStateFlow(false)
    private var looking: Job? = null

    /** The question should be on the screen, as soon as it is in nobody's way. */
    val isDue: StateFlow<Boolean> = asking.asStateFlow()

    /** Called whenever the app comes to the front. */
    fun look() {
        val store = settings.value
        if (!store.asksForSupport || asking.value || looking?.isActive == true) return
        if (store.supportAskAfter == 0L) return waitFor(FIRST_DAYS)
        // One question a day is enough, and the one about a new version matters more.
        if (now() < store.supportAskAfter || now() - store.versionDeclinedAt in 0 until DAY_MS) return
        looking = scope.launch { if (captures() >= ENOUGH) asking.value = true }
    }

    /** Something else was asked first. This comes back on another day. */
    fun putOff() {
        looking?.cancel()
        asking.value = false
    }

    fun later() = waitFor(LATER_DAYS)

    /** The page to give support was opened. Whether anything was given is nobody's business, so this counts as a yes. */
    fun opened() = waitFor(OPENED_DAYS)

    fun never() {
        asking.value = false
        settings.update { it.copy(asksForSupport = false) }
    }

    private fun waitFor(days: Int) {
        asking.value = false
        settings.update { it.copy(supportAskAfter = now() + days * DAY_MS) }
    }

    companion object {
        const val FIRST_DAYS = 14
        const val LATER_DAYS = 90
        const val OPENED_DAYS = 365
        const val ENOUGH = 10
        private const val DAY_MS = 24L * 60 * 60 * 1000

        fun capturesIn(library: Library): Int =
            library.lessons.sumOf { lesson -> lesson.pages.count { page -> page.elements.any { it is Picture || it is Clip } } }
    }
}
