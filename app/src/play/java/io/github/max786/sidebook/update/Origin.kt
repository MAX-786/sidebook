package io.github.max786.sidebook.update

import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Where this build comes from: Google Play. */
object Origin {
    const val IS_PLAY = true

    /** Asks the Play Store on the device, so the app itself needs no access to the internet. */
    suspend fun newest(context: Context): NewVersion? = suspendCancellableCoroutine { waiting ->
        AppUpdateManagerFactory.create(context).appUpdateInfo
            .addOnSuccessListener { info ->
                val isThere = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
                val version = info.availableVersionCode()
                waiting.resume(if (isThere) NewVersion(version, playVersionCode = version) else null)
            }
            .addOnFailureListener { waiting.resumeWithException(it) }
    }
}
