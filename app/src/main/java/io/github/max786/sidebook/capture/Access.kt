package io.github.max786.sidebook.capture

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings

/** The two permissions that Android only gives on its own settings pages. */
object Access {
    fun canShowTab(context: Context): Boolean = Settings.canDrawOverlays(context)

    /**
     * From Android 11 on, an app that sees the screen may also show windows over other apps until the
     * sharing ends. The switch in the settings is only needed before that, or when it was turned off.
     */
    fun mustAskForTab(context: Context): Boolean {
        if (canShowTab(context)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        @Suppress("DEPRECATION") // The replacement is newer than most devices.
        val answer = context.getSystemService(AppOpsManager::class.java)
            .unsafeCheckOpRawNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, Process.myUid(), context.packageName)
        return answer != AppOpsManager.MODE_DEFAULT
    }

    fun tabSettings(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    /** The page of this app, where Android hides the permission to change "restricted settings". */
    fun appSettings(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** Android may block both switches for apps that do not come from a store, until the user allows it. */
    val canBeRestricted: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** False in the build that browsers may install. The app then does without the name and the time of the video. */
    fun hasVideoSwitch(context: Context): Boolean = try {
        context.packageManager.getServiceInfo(watcher(context), 0)
        true
    } catch (missing: PackageManager.NameNotFoundException) {
        false
    }

    // Android can still know the permission from the other build.
    fun canFindVideo(context: Context): Boolean =
        hasVideoSwitch(context) && context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(watcher(context))

    fun videoSettings(context: Context): Intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, watcher(context).flattenToString())
    } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    internal fun watcher(context: Context) = ComponentName(context, MediaWatch::class.java)
}
