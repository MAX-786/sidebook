package io.github.max786.sidebook.capture

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.WindowManager.LayoutParams
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import io.github.max786.sidebook.AppGraph
import io.github.max786.sidebook.MainActivity
import io.github.max786.sidebook.data.AfterCapture
import io.github.max786.sidebook.data.Area
import io.github.max786.sidebook.data.Moment
import io.github.max786.sidebook.data.TapAction
import io.github.max786.sidebook.data.newId
import io.github.max786.sidebook.ui.Arrival
import io.github.max786.sidebook.ui.overlay.AreaSelector
import io.github.max786.sidebook.ui.overlay.Beside
import io.github.max786.sidebook.ui.overlay.CapturePanel
import io.github.max786.sidebook.ui.overlay.RecordedArea
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** What can be chosen in the panel. */
interface OverlayActions {
    fun onAim(target: CaptureTarget)

    fun onScreenshot()

    fun onChooseArea()

    /** [fromBefore]: goes back ten seconds in the video first. */
    fun onRecord(fromBefore: Boolean)

    fun onWrite()

    fun onStop()
}

/**
 * One stretch of taking notes, from "Start capturing" until "Stop". Android may end the sharing of
 * the screen in between, for example when the screen is locked. Where the tab may stay without it, the
 * next tap asks for it again. Otherwise a notification does.
 *
 * Everything here runs on the main thread. Only one thing is captured at a time.
 */
internal class Capturing(private val service: CaptureService, private val graph: AppGraph) : OverlayActions {
    private class Share(val projection: MediaProjection, val screen: ScreenSource)

    private class Choice(val area: Area, val record: Boolean)

    private enum class Sound { On, Off, NotAllowed }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val encoding = Dispatchers.IO.limitedParallelism(1)
    private val control = graph.capture
    private val settings get() = graph.settings.value
    private val windows = OverlayWindows(service, ::screenChanged)
    private val playback = Playback(service)
    private val power = service.getSystemService(PowerManager::class.java)
    private val pages = PageMaker(graph.notes, { settings }, graph.images::keep)
    private val tab = EdgeTab(windows, graph.settings, ::onTap, ::openPanel)
    private val beside = BesideWindow(windows, tab, scope)
    private val landing = LandingWindow(windows, control, graph.settings)
    // Not the cache folder: Android empties that when storage gets low, also while a clip is being written into it.
    private val clips = File(service.noBackupFilesDir, "clips")

    private var share: Share? = null
    private var size = windows.screen()
    private var panel: View? = null
    private var work: Job? = null
    private var asking: Job? = null
    private var recording: Job? = null
    private var choosing: CompletableDeferred<Choice?>? = null
    private var endOfClip: CompletableDeferred<Unit>? = null

    /** Stopped, but a clip may still have to be finished. */
    var isClosing = false
        private set

    /** Where that clip goes. The next stretch may already have begun, with another lesson. */
    private var lastTarget: CaptureTarget? = null

    /** Before Android 15, the sharing goes on while the device is locked. A clip must not. */
    private val onLocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            endOfClip?.complete(Unit)
        }
    }

    init {
        // What was left when the app was closed in the middle of a clip.
        clips.deleteRecursively()
        service.registerReceiver(onLocked, IntentFilter(Intent.ACTION_SCREEN_OFF))
        scope.launch {
            control.place.collect { place ->
                // A clip would go on with this app in it, or with the wrong side of a divided screen.
                endOfClip?.complete(Unit)
                val isInFront = place == AppPlace.InFront
                tab.isVisible = !isInFront
                if (isInFront) {
                    closePanel()
                    beside.close()
                } else {
                    explainOnce()
                }
            }
        }
        scope.launch {
            // Chosen in the settings, while the tab is there already.
            graph.settings.state.map { it.tabOnRight }.distinctUntilChanged().collect { if (it != tab.onRight) tab.place() }
        }
        scope.launch {
            // Another lesson can be chosen in the app as well, and a lesson can get another name.
            combine(control.target, graph.notes.library) { target, library -> library.nameOf(target) }
                .distinctUntilChanged()
                .collect { if (!isClosing) service.updateNotification() }
        }
    }

    // Sharing the screen

    fun shareScreen(projection: MediaProjection) {
        endSharing()
        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    if (share?.projection !== projection) return
                    endSharing()
                    // With the view of the screen, Android has also taken back what allowed the tab.
                    if (!Access.canShowTab(service)) leave(offersToGoOn = true)
                }
            },
            Handler(Looper.getMainLooper()),
        )
        size = windows.screen()
        share = try {
            Share(projection, ScreenSource(projection, size))
        } catch (failure: Exception) {
            Log.w(TAG, "Could not share the screen", failure)
            // Said before Android takes back what lets the words appear.
            beside.show(Beside.Words("Android did not share the screen. Tap the tab to try again."))
            projection.stop()
            null
        }
        sharingChanged()
    }

    /** Stopped by the user, by Android, or because a new permission replaces the old one. */
    private fun endSharing() {
        val ended = share ?: return
        share = null
        endOfClip?.complete(Unit)
        val clip = recording
        // Not in the scope of this object, which may be about to end.
        graph.scope.launch {
            // A clip still needs the screen for its last picture.
            clip?.join()
            ended.screen.release()
            ended.projection.stop()
        }
        sharingChanged()
    }

    private fun sharingChanged() {
        control.sharingIs(share != null)
        if (tab.look !is TabLook.Recording) tab.look = restingLook()
        service.sharingIs(share != null)
    }

    private fun restingLook() = if (share == null) TabLook.Asleep else TabLook.Ready

    // The tab

    fun onTap() {
        val clip = endOfClip
        if (clip != null) {
            clip.complete(Unit)
            return
        }
        beside.close()
        if (share == null) return askForScreen()
        inMyArea(capture = ::takePicture)
    }

    /** With the part of the screen that was chosen, if one is wanted. Asks for it where none was chosen yet. */
    private fun inMyArea(fromBefore: Boolean = false, capture: (Area?) -> Unit) {
        val area = if (settings.tap == TapAction.Area) areaOf(others()) ?: return chooseArea(fromBefore) else null
        capture(area)
    }

    private fun areaOf(place: IntRect): Area? = settings.areaFor(place.width, place.height, isBelow = place.top > 0)

    private fun askForScreen() {
        val target = control.target.value ?: return
        // A second tap can come before the question is there.
        if (asking?.isActive == true) return
        asking = scope.launch {
            if (control.ask(service, CaptureActivity.startFromOutside(service, target))) return@launch
            service.offerToGoOn(target)
            beside.show(Beside.Words("This device did not let the question appear. Go on from the notification."))
        }
    }

    private fun openPanel() {
        if (panel != null || work?.isActive == true) return
        beside.close()
        hasSeen(HOLD_HINT)
        val canGoBack = playback.video()?.canSeek == true
        panel = windows.add(windows.params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) {
            CapturePanel(graph, tab.bounds, windows.area(clearOfCameras = true), tab.onRight, canGoBack, areaOf(others()) != null, this, ::closePanel)
        }
    }

    private fun closePanel() {
        panel?.let(windows::remove)
        panel = null
    }

    fun findTab() {
        tab.reset()
        beside.show(
            Beside.Words(
                if (tab.isVisible) "Here it is. Drag it to where it suits you."
                else "The tab waits at the edge of the screen, for when you are back at the video.",
            ),
        )
    }

    /** Can be called more often than the screen changes. */
    fun screenChanged() {
        val now = windows.screen()
        if (!tab.place() && now == size) return
        closePanel()
        if (now == size) return
        size = now
        landing.end()
        // The chosen part of the screen belongs to the way it was held before.
        endOfClip?.complete(Unit)
        choosing?.complete(null)
    }

    /** First how to capture. The next time, usually after the first page, what else the tab can do. */
    private fun explainOnce() {
        val (hint, words) = when {
            TAP_HINT !in settings.hintsSeen -> TAP_HINT to "Tap to capture this moment. Hold for more."
            HOLD_HINT !in settings.hintsSeen -> HOLD_HINT to "Hold the tab to record a clip, or to capture a part of the screen."
            else -> return
        }
        beside.show(Beside.Words(words), HINT_MS)
        hasSeen(hint)
    }

    private fun hasSeen(hint: String) {
        if (hint !in settings.hintsSeen) graph.settings.update { it.copy(hintsSeen = it.hintsSeen + hint) }
    }

    // What the panel offers

    override fun onAim(target: CaptureTarget) = control.aimAt(target)

    override fun onScreenshot() = onceShared { inMyArea(capture = ::takePicture) }

    override fun onChooseArea() = onceShared { chooseArea() }

    override fun onRecord(fromBefore: Boolean) = onceShared { inMyArea(fromBefore) { recordClip(it, fromBefore) } }

    override fun onWrite() {
        closePanel()
        alone {
            val moment = playback.video()?.moment()
            if (settings.pauseVideo) playback.pause()
            open(pages.addEmpty(target(), moment))
        }
    }

    override fun onStop() = stop()

    private fun onceShared(action: () -> Unit) {
        if (share != null) return action()
        closePanel()
        askForScreen()
    }

    // Capturing

    private fun alone(action: suspend () -> Unit) {
        if (work?.isActive == true) return
        work = scope.launch {
            try {
                action()
            } finally {
                landing.end()
            }
        }
    }

    private fun target(): CaptureTarget =
        (if (isClosing) lastTarget else control.target.value) ?: CaptureTarget.NewLesson(settings.lastNotebookId.orEmpty())

    private val opensPage get() = settings.afterCapture == AfterCapture.OpenPage && !isClosing

    /** The page will take the place of what is on the screen now. In a split screen it opens beside it. */
    private val opensInFront get() = opensPage && control.place.value == AppPlace.Hidden

    private fun takePicture(area: Area?) = alone {
        // Read before the video is paused, and before the user can move on.
        val moment = playback.video()?.moment()
        val seen = look() ?: return@alone
        keepPicture(seen, area, moment)
    }

    private suspend fun keepPicture(seen: Seen, area: Area?, moment: Moment?) = coroutineScope {
        val cutting = async(Dispatchers.Default) { seen.keep(area) }
        if (opensInFront && !landing.isShown) landing.begin(seen.screen, seen.chosen(area))
        // Only now, because players show their controls when they are paused.
        if (opensPage && settings.pauseVideo) playback.pause()
        val kept = cutting.await()
        if (kept == null) {
            landing.end()
            // What was seen cannot be kept, but the place in the video can.
            val made = pages.addEmpty(target(), moment)
            if (opensPage) {
                open(made, "The screen was black. This app may not allow screenshots, so here is an empty page.")
            } else {
                aim(made)
                beside.show(Beside.Words("The screen was black. This app may not allow screenshots, so an empty page was added."))
            }
        } else {
            landing.keep(kept.part)
            val words = if (kept.isDoubtful) "Is the picture black? Then this app does not allow screenshots." else null
            present(pages.addPicture(target(), kept.picture, moment), kept.picture, words)
        }
    }

    private fun chooseArea(fromBefore: Boolean = false) = alone {
        val moment = playback.video()?.moment()
        val seen = look() ?: return@alone
        playback.pause()
        val choice = CompletableDeferred<Choice?>()
        choosing = choice
        val still = seen.screen.asImageBitmap()
        val place = seen.others
        val last = areaOf(place) ?: settings.areas.firstOrNull()?.area
        val window = windows.add(windows.params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) {
            AreaSelector(
                still,
                last?.on(place),
                place,
                windows.area(clearOfCameras = true),
                onCancel = { choice.complete(null) },
                onChosen = { part, record -> choice.complete(Choice(part.areaOn(place), record)) },
            )
        }
        val chosen = try {
            choice.await().also {
                if (it?.record != false || !opensInFront) return@also
                landing.begin(seen.screen, seen.chosen(it.area))
                landing.isUp()
            }
        } finally {
            choosing = null
            windows.remove(window)
        }
        if (chosen == null) {
            // Locking the screen ends this, too. Then nothing may begin to play.
            if (!service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) playback.resume()
            return@alone
        }
        graph.settings.update { it.withArea(chosen.area, place.width, place.height, isBelow = place.top > 0) }
        if (chosen.record) {
            val sound = askForSound() ?: return@alone
            val from = playback.resume().let { if (fromBefore) goBack(moment) ?: it else it }
            record(chosen.area, if (from != null) moment?.copy(positionMs = from) else moment, sound)
        } else {
            // It was only paused to choose.
            if (!opensPage || !settings.pauseVideo) playback.resume()
            keepPicture(seen, chosen.area, moment)
        }
    }

    private fun recordClip(area: Area?, fromBefore: Boolean) = alone {
        closePanel()
        val sound = askForSound() ?: return@alone
        val moment = playback.video()?.moment()
        val from = if (fromBefore) goBack(moment) else null
        record(area, if (from != null) moment?.copy(positionMs = from) else moment, sound)
    }

    /** Lets the video play from ten seconds before [moment] and returns that place. Null when that is not possible. */
    private suspend fun goBack(moment: Moment?): Long? {
        val from = ((moment?.positionMs ?: return null) - BACK_MS).coerceAtLeast(0)
        val video = playback.video()?.takeIf { it.seekTo(from) } ?: return null
        video.play()
        // Players need a moment to show the new place.
        delay(500)
        return from
    }

    /** Comes before the place in the video is read, because the video can run on behind the question. Null when nothing is to be recorded. */
    private suspend fun askForSound(): Sound? {
        // Asking again before every clip would be a nuisance. The switch in the settings tells why there is no sound.
        if (!settings.clipSound || control.isSoundRefused(service)) return Sound.Off
        return when (control.askForSound(service)) {
            SoundAnswer.Allowed -> Sound.On
            SoundAnswer.NotAsked, SoundAnswer.Refused -> Sound.NotAllowed
            SoundAnswer.Left -> {
                beside.show(Beside.Words("Nothing was recorded, because the question about the sound was left open."))
                null
            }
        }
    }

    private suspend fun record(area: Area?, moment: Moment?, sound: Sound) {
        val isTurned = windows.isTurned
        val seen = look() ?: return
        val share = share ?: return
        val region = withContext(Dispatchers.Default) { if (seen.isBlack()) null else seen.part(area, goesOn = true) }
            ?: return beside.show(Beside.Words("The screen is black. This app may not allow recording."))
        val isDoubtful = withContext(Dispatchers.Default) { seen.isDoubtful(area) }
        if (isStorageFull()) return beside.show(Beside.Words("Nothing was recorded, because the storage is almost full."))
        // Stopped before the clip has begun. Nobody would wait for it.
        if (isClosing) return

        val limitMs = settings.clipSeconds * 1000L
        val isInClip = region.overlaps(tab.bounds)
        tab.look = TabLook.Recording(SystemClock.elapsedRealtime(), limitMs, isInClip)
        var outline = if (area != null) outline(region) else null
        fun removeOutline() {
            outline?.let(windows::remove)
            outline = null
        }
        val end = CompletableDeferred<Unit>()
        endOfClip = end
        var clip: RecordedClip? = null
        var ranOut = false
        val job = scope.launch {
            try {
                clips.mkdirs()
                val recorder = withContext(encoding) {
                    val file = File(clips, "${newId()}.mp4")
                    ClipRecorder(
                        share.screen, share.projection, service.applicationInfo.uid, region, file, sound == Sound.On,
                        isAsBefore = { windows.isTurned == isTurned && power.isInteractive },
                        onFailed = { end.complete(Unit) },
                    )
                }
                val look = TabLook.Recording(SystemClock.elapsedRealtime(), limitMs, isInClip)
                tab.look = look
                try {
                    withTimeoutOrNull(limitMs) {
                        // A file that could not be finished would be lost as a whole. So the clip ends before that.
                        while (!ranOut && withTimeoutOrNull(1_000) { end.await() } == null) ranOut = isStorageFull()
                    }
                } finally {
                    withContext(NonCancellable) {
                        val ended = look.copy(slim = false, endedAtMs = SystemClock.elapsedRealtime())
                        // Shows that the tap was noticed. A tab that is in the clip waits for its last picture.
                        if (!isInClip) tab.look = ended
                        withContext(encoding) { recorder.end() }
                        tab.look = ended
                        removeOutline()
                        clip = withContext(encoding) { recorder.finish() }
                    }
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                Log.w(TAG, "Could not record a clip", failure)
            }
        }
        recording = job
        job.join()
        recording = null
        endOfClip = null
        removeOutline()
        tab.look = restingLook()

        val recorded = clip ?: return beside.show(Beside.Words("The clip could not be recorded. Please try again."))
        if (opensPage && settings.pauseVideo) playback.pause()
        val words = when {
            ranOut -> "The clip ended early, because the storage is almost full."
            isDoubtful -> "Is the clip black? Then this app does not allow recording."
            sound == Sound.NotAllowed -> "This clip has no sound, because Sidebook may not use the microphone. You can allow it in Android's settings."
            sound == Sound.On && !recorded.hasSound && playback.wasHeard -> "This clip has no sound. The app may not allow recording it."
            else -> null
        }
        present(pages.addClip(target(), recorded, moment), recorded.poster, words)
    }

    /** Asks about a folder that is always there. For one that is still to be made, the answer would be 0. */
    private suspend fun isStorageFull() = withContext(Dispatchers.IO) { service.noBackupFilesDir.usableSpace < LITTLE_SPACE }

    private fun outline(region: IntRect): View {
        val params = windows.params(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.FLAG_NOT_TOUCHABLE)
        // Android passes touches on to the app below only through windows that are not quite opaque.
        params.alpha = 0.78f
        return windows.add(params) {
            RecordedArea(Rect(region.left.toFloat(), region.top.toFloat(), region.right.toFloat(), region.bottom.toFloat()))
        }
    }

    /** The screen without the tab. Other apps are in the part [others], and the bars of the system left [free]. */
    private class Seen(val screen: Bitmap, val others: IntRect, free: IntRect) {
        private val video = others.intersect(free)

        fun isBlack(part: IntRect = video, share: Float = 0.999f) = screen.pixels(part).isBlack(share)

        /** Null when there is nothing to keep. */
        fun keep(area: Area?): Kept? = if (isBlack()) null else part(area).let { Kept(it, screen.cut(it), isDoubtful(area)) }

        /**
         * Next to nothing can be seen. Around a video that is kept from other apps, the buttons of the player can still
         * be there, so a chosen [area] is looked at by itself. It may be black for a good reason, before the first note.
         */
        fun isDoubtful(area: Area?): Boolean = isBlack(if (area != null) chosen(area) else video, share = 0.97f)

        /** [area] as it was chosen, or all there is of other apps. */
        fun chosen(area: Area?): IntRect = area?.on(others) ?: others

        /** The same without the bars around the video. [goesOn]: more is still to come there. */
        fun part(area: Area?, goesOn: Boolean = false): IntRect =
            if (area != null) chosen(area)
            else screen.pixels(others).withoutBars(video.translate(-others.topLeft), goesOn).translate(others.topLeft)
    }

    private class Kept(val part: IntRect, val picture: Bitmap, val isDoubtful: Boolean)

    /** All of the screen, or the other side of it when this app has taken one. */
    private fun others(): IntRect {
        val screen = windows.screen()
        val all = IntRect(0, 0, screen.width, screen.height)
        val own = if (control.place.value == AppPlace.BesideOthers) control.window?.place() else null
        // The line between the two sides is 10 dp wide.
        return if (own == null) all else all.beside(own, divider = screen.dpi / 16)
    }

    /** Null when it did not work, and the user knows. */
    private suspend fun look(): Seen? {
        val share = share
        if (share == null) {
            closePanel()
            askForScreen()
            return null
        }
        control.window?.putKeyboardAway()
        windows.hide()
        closePanel()
        beside.close()
        val now = windows.screen()
        val free = windows.free()
        val others = others()
        var picture = share.screen.still(now)
        val first = picture
        if (first != null && withContext(Dispatchers.Default) { first.pixels().isBlack() }) {
            // Right after the sharing starts, the first picture can be empty.
            delay(150)
            picture = share.screen.still(now) ?: first
        }
        windows.show()
        if (picture == null) beside.show(Beside.Words("The screen could not be captured. Please try again."))
        return picture?.let { Seen(it, others, free) }
    }

    // Afterwards

    private suspend fun present(made: NewPage?, picture: Bitmap, words: String? = null) {
        if (made == null) {
            landing.end()
            beside.show(Beside.Words("This could not be saved. The storage may be full."))
            playback.resume()
            return
        }
        if (opensPage) return open(made, words)
        aim(made)
        val lesson = graph.notes.lesson(made.lesson.id) ?: return
        val number = lesson.pages.indexOfFirst { it.id == made.page.id } + 1
        beside.show(
            Beside.Saved(small(picture).asImageBitmap(), "Page $number", lesson.title, words) {
                beside.close()
                alone {
                    if (settings.pauseVideo) playback.pause()
                    open(made, words)
                }
            },
        )
    }

    /** Goes on in the same lesson. */
    private fun aim(made: NewPage) {
        val target = if (isClosing) lastTarget else control.target.value
        val same = (target as? CaptureTarget.Into)?.takeIf { it.lessonId == made.lesson.id }
        // Without a video, for example during an advertisement, the choice is still to come true.
        val isStillChosen = made.page.moment?.video == null && same?.isChosen == true
        // The first page tells the name if the link came without one.
        val video = same?.video?.let { it.copy(title = it.title ?: made.page.moment?.video) }
        val next = CaptureTarget.Into(made.lesson.id, isStillChosen, video)
        if (!isClosing) return onAim(next)
        lastTarget = next
        if (control.target.value == null) control.remember(made.lesson.id)
    }

    private suspend fun open(made: NewPage, words: String? = null) {
        aim(made)
        landing.headFor(made.page)
        graph.arrivals.sendAhead(Arrival.captured(made.lesson.id, made.page.id, made.clipId, words))
        val intent = MainActivity.openPage(service, made.lesson.id, made.page.id, made.clipId, words)
        service.startActivity(intent)
        // Some makers, Xiaomi for example, silently refuse to open an app from the background.
        if (withTimeoutOrNull(OPEN_MS) { control.place.first { it != AppPlace.Hidden } } == null) {
            landing.end()
            service.offer(intent)
            beside.show(Beside.Words("Your page is ready. Open it from the notification."))
        }
        landing.land()
    }

    private fun small(picture: Bitmap): Bitmap {
        val scale = 240f / max(picture.width, picture.height)
        if (scale >= 1) return picture
        return Bitmap.createScaledBitmap(picture, max(1, (picture.width * scale).roundToInt()), max(1, (picture.height * scale).roundToInt()), true)
    }

    fun resumeVideo() {
        scope.launch { playback.resumeWhenReady() }
    }

    // The end

    fun stop() = leave(offersToGoOn = false)

    private fun leave(offersToGoOn: Boolean) {
        if (isClosing) return
        isClosing = true
        lastTarget = control.target.value
        // To everybody else, it is over now.
        control.ended()
        closePanel()
        choosing?.complete(null)
        endOfClip?.complete(Unit)
        scope.launch {
            // Everything is saved before it goes away. A slow device needs its time to finish a clip.
            withTimeoutOrNull(30_000) { recording?.join() }
            withTimeoutOrNull(8_000) { work?.join() }
            service.finish()
            // In the lesson that the last clip has just got.
            val target = lastTarget
            if (offersToGoOn && target != null && control.target.value == null) service.offerToGoOn(target)
        }
    }

    /** Removes everything at once. */
    fun close() {
        isClosing = true
        service.unregisterReceiver(onLocked)
        endSharing()
        windows.close()
        scope.cancel()
    }

    private companion object {
        const val TAG = "Sidebook"
        const val TAP_HINT = "tab"
        const val HOLD_HINT = "hold the tab"
        const val HINT_MS = 7_000L
        const val BACK_MS = 10_000L
        const val OPEN_MS = 1_500L

        /** Enough to finish a clip and its page. */
        const val LITTLE_SPACE = 20_000_000L
    }
}
