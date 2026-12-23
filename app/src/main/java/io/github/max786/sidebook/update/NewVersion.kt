package io.github.max786.sidebook.update

import android.util.Log
import io.github.max786.sidebook.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The newest version there is, as the file latest.json in the repository tells it. */
@Serializable
data class NewVersion(
    val versionCode: Int,
    val versionName: String? = null,
    /** What is new, in a few short sentences. */
    val news: List<String> = emptyList(),
    /** The version that everybody can get from Google Play. It can be behind, because Google looks at every version first. */
    val playVersionCode: Int = 0,
) {
    val isOnPlay: Boolean get() = playVersionCode >= versionCode

    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun read(text: String): NewVersion = json.decodeFromString(serializer(), text)
    }
}

/** Looks for a new version now and then, and remembers what the user said to it. */
class NewVersions(
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    private val installed: Int,
    /** This app was made for Google Play, so only what is there counts. */
    private val fromPlay: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
    private val ask: suspend () -> NewVersion,
) {
    private val found = MutableStateFlow<NewVersion?>(null)
    private var looking: Job? = null

    /** What the user should be told about. Null most of the time. */
    val offer: StateFlow<NewVersion?> = found.asStateFlow()

    /** Called whenever the app comes to the front. Asks once a day at most. */
    fun look() {
        val store = settings.value
        if (!store.tellsNewVersions || looking?.isActive == true || isWithin(store.versionLookedAt, DAY_MS)) return
        looking = scope.launch {
            val newest = try {
                ask()
            } catch (failure: Exception) {
                // Without a connection, for example. The next time will do.
                Log.i("Sidebook", "Could not look for a new version: $failure")
                return@launch
            }
            settings.update { it.copy(versionLookedAt = now()) }
            if (newest.versionCode <= installed || fromPlay && !newest.isOnPlay) return@launch
            val current = settings.value
            if (current.versionDeclined == newest.versionCode && isWithin(current.versionDeclinedAt, WEEK_MS)) return@launch
            found.value = newest
        }
    }

    /** The user has seen it. The same version is not mentioned again for a week. */
    fun answered() {
        val version = found.value ?: return
        found.value = null
        settings.update { it.copy(versionDeclined = version.versionCode, versionDeclinedAt = now()) }
    }

    /** False as well when the clock was set back since. */
    private fun isWithin(since: Long, time: Long) = now() - since in 0 until time

    private companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val WEEK_MS = 7 * DAY_MS
    }
}
