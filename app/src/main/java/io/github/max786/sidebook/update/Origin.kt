package io.github.max786.sidebook.update

import io.github.max786.sidebook.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Where this build comes from, and where it hears about new versions. */
object Origin {
    /** From Google Play, and not from GitHub. */
    const val IS_PLAY = BuildConfig.IS_PLAY

    private const val LATEST = "https://raw.githubusercontent.com/MAX-786/sidebook/main/latest.json"
    private const val PATIENCE_MS = 10_000
    private const val MOST_CHARS = 20_000

    /** Reads a small public file. This is all that the app ever asks the internet for, and it sends nothing about the user. */
    suspend fun newest(): NewVersion = withContext(Dispatchers.IO) {
        val connection = URL(LATEST).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = PATIENCE_MS
            connection.readTimeout = PATIENCE_MS
            // Android would name the device here.
            connection.setRequestProperty("User-Agent", "Sidebook")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Answer ${connection.responseCode}")
            val text = connection.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(MOST_CHARS)
                var size = 0
                while (size < MOST_CHARS) {
                    val count = reader.read(buffer, size, MOST_CHARS - size)
                    if (count < 0) break
                    size += count
                }
                String(buffer, 0, size)
            }
            NewVersion.read(text)
        } finally {
            connection.disconnect()
        }
    }
}
