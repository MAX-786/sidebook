package io.github.max786.sidebook.data

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Runs file writes one after the other on a background thread, in the order they were asked for.
 * Asking again under the same key replaces a write that has not started, so a page being written
 * on is saved a few times a second at most, always with its newest ink.
 */
internal class WriteQueue(private val scope: CoroutineScope) {
    private val thread = Dispatchers.IO.limitedParallelism(1)
    private val tasks = LinkedHashMap<String, () -> Unit>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val failed = MutableStateFlow(false)

    val failing: StateFlow<Boolean> = failed.asStateFlow()

    /** Starts to write, but not before [first] has run. */
    fun start(first: () -> Unit) {
        scope.launch(thread) {
            first()
            for (signal in wake) {
                delay(SETTLE_MS)
                runAll()
                if (failed.value) {
                    delay(RETRY_MS)
                    wake.trySend(Unit)
                }
            }
        }
    }

    fun put(key: String, task: () -> Unit) {
        synchronized(tasks) {
            // Moves to the end of the line, so a delete after an undo stays after it.
            tasks.remove(key)
            tasks[key] = task
        }
        wake.trySend(Unit)
    }

    /** Writes everything now. False when something could not be written. That is kept, and tried again later. */
    suspend fun flush(): Boolean = withContext(thread) { runAll() }

    /**
     * Finishes all writes, then runs [task] while no other write can happen. Failures go to the caller. It is
     * not run at all while earlier writes fail, because then the files are older than the notes.
     */
    suspend fun exclusively(task: () -> Unit) = withContext(thread) {
        if (!runAll()) throw IOException("Earlier changes cannot be written")
        task()
    }

    private fun runAll(): Boolean {
        val retry = LinkedHashMap<String, () -> Unit>()
        while (true) {
            val (key, task) = synchronized(tasks) {
                val next = tasks.entries.firstOrNull()?.toPair() ?: return@synchronized null
                tasks.remove(next.first)
                next
            } ?: break
            try {
                task()
                // Or an older version that failed before would later replace this one.
                retry.remove(key)
            } catch (failure: IOException) {
                Log.e("Sidebook", "Could not write $key", failure)
                retry[key] = task
            }
        }
        // Keep what could not be written, unless something newer is waiting under the same key.
        synchronized(tasks) { retry.forEach { (key, task) -> tasks.putIfAbsent(key, task) } }
        failed.value = retry.isNotEmpty()
        return retry.isEmpty()
    }

    private companion object {
        const val SETTLE_MS = 250L
        const val RETRY_MS = 5_000L
    }
}
