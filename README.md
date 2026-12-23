<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/logo/sidebook-dark.svg">
  <img src="docs/logo/sidebook.svg" width="120" alt="">
</picture>

# Sidebook

**Write on any video lesson.**

Sidebook is an Android app for people who learn from videos. While a lesson plays, a faint tab waits at the edge of the screen. One tap turns the moment into a page, the video pauses, and you write on it with a pen, a finger or the keyboard. *Done* takes you back to the video, and the next tap adds the next page. The pages about a video are a lesson, lessons fill a notebook, and later you read it like a book.

It began with learning the piano from YouTube on a tablet. It works for every subject, with almost every video app, and on phones too. It is free for personal use.

### [Download Sidebook](https://github.com/MAX-786/sidebook/releases/latest/download/sidebook.apk)

8 MB, for Android 10 and newer. [How to install it](#installing)

[The full version](#the-full-version) also knows the name and the time of the video. It takes one more step to install.

![A captured moment of a piano lesson with handwritten notes around it](docs/pictures/write.png)

| | |
|---|---|
| ![The tab at the edge of a playing video, with its panel open](docs/pictures/capture.png) | ![A notebook with its lessons in sections](docs/pictures/library.png) |
| The tab over a video. Hold it for a clip or a part of the screen. | A notebook. Lessons are filed by themselves and can be dragged anywhere. |
| ![The end of one page and the beginning of the next, as they are scrolled](docs/pictures/read.png) | ![A clip with notes that appear at their second](docs/pictures/clip.png) |
| Reading. The pages go on without a break, and tabs lead to each of them. | A clip with notes at the second they belong to, as slow as you need. |

## A lesson with Sidebook

1. Open your notebook, tap **Start capturing**, and open the video.
2. Tap the tab when something matters. The page opens, and the video waits.
3. Write, then tap **Done**. The video plays on.
4. Tap the tab again whenever something matters. Each time, the lesson gets another page.

For the next video, hold the tab and tap **Start a new lesson**. If you stop and come back later, **Start capturing** asks whether to go on with the same lesson.

If the notes on several videos belong together, choose one lesson for all of them, a new one or one that you have. It is the first of the settings, **Captures go to**. While you watch, hold the tab and tap the name of the lesson.

You can also begin in the video app: tap Share and choose Sidebook, or put its button into Android's quick settings. On a tablet, split screen works as well: the video on one side, your page on the other.

## What it can do

**Capture**
- One tap for a picture and a page to write on. If you would rather keep watching and write later, set that once.
- A part of the screen instead of all of it. Sidebook remembers which part.
- Short clips with sound. If you notice too late that something mattered, one button goes back 10 seconds and records from there.\*
- The status bar and black edges are cut off.

**Write**
- Pen with pressure, highlighter, eraser, text and lasso. Your hand can rest on the screen. Fingers scroll and zoom.
- Pages lie one below the other, as wide as the screen, with only a line between them. If you would rather turn them, there is a switch in the menu of the page.
- At the end, pull the last page up and hold it for a moment to add another one. Or tap **+** to choose the paper: lines, grid, dots, music staves or plain.
- On a clip, a note appears at its second, or stays for the whole clip. Play it at half or a quarter of the speed, and repeat a part.

**Keep**
- Notebooks, sections such as Unit 1 and Unit 2, and lessons.
- A lesson for every video, or one lesson that you choose for everything. The full version notices when another video is on, and begins a new lesson for it.\*
- Hold a lesson to drag it to another section or notebook. Choose several to move, send or delete them together, or to combine them into one.
- A lesson can be divided at any page.
- Search finds lessons, sections and typed notes.
- Deleted lessons and pages can be put back for 30 days.

**Revise**
- Read a lesson or a whole notebook like a book.
- Mark pages to practise and go through only those. Hide your notes to test yourself.
- Tap the time on a page to get back to the video.\*

**Share**
- Send a lesson, a section or a notebook as one `.sidebook` file, for example with WhatsApp. On the other device it can be read, edited and played.
- Save or print a PDF in A4.
- Keep a backup of everything in one file.

\* In [the full version](#the-full-version).

## Installing

1. On Samsung devices, **Auto Blocker** stops every app that is not from a store. Turn it off first. It is in Settings, under Security and privacy.
2. Open [the download link](https://github.com/MAX-786/sidebook/releases/latest/download/sidebook.apk) on your tablet or phone, and open the file when it is there.
3. Android asks once whether your browser may install apps. Allow it.
4. Play Protect does not know Sidebook yet and offers to scan it. Tap **Scan app**. After about a minute it says whether the app looks safe, and you can install it.

Turn Auto Blocker on again afterwards. For an update it has to be off once more.

Each time you start capturing, Android asks whether Sidebook may see the screen. Choose **Share entire screen**.

### The full version

[Download the full version](https://github.com/MAX-786/sidebook/releases/latest/download/sidebook-full.apk)

This is the same app, but it can ask the player which video is on, and where it is. So

- lessons get the name of their video, and all notes on one video go to the same lesson,
- each page remembers its second, and one tap brings you back to the video,
- a clip can start 10 seconds back, and after *Done* the video goes on three seconds earlier, so you miss nothing.

Android gives this only to apps with *notification access*. Sidebook does not read notifications. [The part of it that has this access](app/src/main/java/io/github/max786/sidebook/capture/MediaWatch.kt) is empty.

Because fraudsters misuse notification access, Google Play Protect in many countries [stops apps that ask for it](https://developers.google.com/android/play-protect/warning-dev-guidance) when they come from a browser, a messenger or a file manager. If it says "App blocked to protect your device", there are two ways to install the full version all the same. On Samsung devices, Auto Blocker has to be off for both.

- **With a computer.** Turn on USB debugging on the device, connect it and run `adb install -r sidebook-full.apk`.
- **On the device.** In the Play Store, tap your picture, **Play Protect** and the gear. Tap the switch **Scan apps with Play Protect**, choose **Pause**, and install Sidebook. The scan comes back by itself the next day, or at once when you tap the switch again.

It goes over the other version, and your notes stay. Then turn on **Find my place in the video** in Sidebook's settings. For an update, take the full version again.

<details>
<summary>Android says "Restricted setting" or "App was denied access"</summary>

Android 13 and newer protect a few switches in apps that do not come from a store. After you have tapped the grey switch once:

1. Open Android's Settings, Apps, Sidebook.
2. Tap the three dots at the top (on some devices the entry is at the bottom of the page) and choose **Allow restricted settings**.
3. Go back to the switch.

This is needed once, and only for "Find my place in the video" and "Keep the tab after a break". Everything else works without it.
</details>

<details>
<summary>Android says that the developer is not verified</summary>

From 2027, Android checks, one region after the other, whether the developer of an app is registered with Google. Sidebook is not. If it is installed on your device already, it keeps working. For a new installation or an update, Android then has a setting for apps from unverified developers. It is set up once per device, and takes a restart and a day of waiting. [Google explains the steps](https://developer.android.com/developer-verification/guides/faq).
</details>

## Good to know

- Drag the tab up or down, on the left or the right edge. Only the bottom stays free, for the buttons of the player. How faint the tab is can be set. Samsung's Edge panel has its handle on the right edge, too, so if the two get in each other's way, move one of them.
- On newer versions of Android, locking the device ends the sharing of the screen. Everything is saved by then. A notification offers to go on, and Android asks again whether Sidebook may see the screen. On older versions the sharing goes on until you stop it.
- Apps that protect their videos, such as Netflix, only show a black picture to other apps.
- In the full version, YouTube tells Sidebook the name and the time of a video, but not its link. For a jump to the exact second, share the video with Sidebook once. Without that, Sidebook searches for its name.
- On Android 10, the status bar and the navigation buttons are part of the picture unless the video fills the screen.

## Privacy

There is no account, no server and no tracking. The only thing Sidebook asks the internet for is whether there is a new version: once a day at most, it reads [a small file](latest.json) here on GitHub. You can turn that off in the settings. Your notes are files in the app's own folder. They leave the device only when you send or save them, or when you set up a new device from the old one. Uninstalling Sidebook deletes them, so save a backup first. An update never touches them.

The whole [privacy policy](PRIVACY.md) is short, too.

## Support Sidebook

Sidebook is made by one person in their free time. A star, a word to a friend and [a report when something goes wrong](https://github.com/MAX-786/sidebook/issues/new) all help. [More ways to help](SUPPORT.md)

If you want to give something, you can do it once or every month, with any amount: [sponsor MAX-786 on GitHub](https://github.com/sponsors/MAX-786).

## Building it

You need JDK 17 and the Android SDK.

```sh
./gradlew :app:assembleDebug              # the full version, in app/build/outputs/apk/debug
./gradlew :app:testDebugUnitTest          # tests on the computer
./gradlew :app:connectedDebugAndroidTest  # tests on a device: pen strokes, sound, PDF
```

To sign a release, put a `keystore.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword` beside `settings.gradle.kts`, then run `./gradlew :app:assembleRelease` for the full version, `:app:assembleBasic` for the one without notification access, or `:app:bundlePlay` for Google Play.

The app is written in Kotlin with Jetpack Compose and has one module. The packages below `io.github.max786.sidebook`:

| | |
|---|---|
| `data` | Notes, settings and search. Notes are plain files: JSON, ink, JPEG and MP4. |
| `capture` | The shared screen, the tab, pictures and clips, and what the video app is playing. |
| `ink` | Pen strokes and the painting of pages. |
| `export` | `.sidebook` files and PDF. |
| `update` | Looks for a new version. |
| `ui` | The screens. `ui/canvas` holds the path from the pen to the screen. |

A `.sidebook` file is a zip archive with the same files. [NotebookFile.kt](app/src/main/java/io/github/max786/sidebook/export/NotebookFile.kt) describes it.

## Licence

Copyright 2026 MAX-786. The source is open to read, use, change and share under the [PolyForm Noncommercial License 1.0.0](LICENSE.md):

- **Free** for yourself, for learning and hobbies, and for schools, charities and other noncommercial organisations.
- **Not allowed** is commercial use, for example selling Sidebook or a changed version of it, or using it in a business.

Versions 1.0 and 1.1 were released under the MIT License, and stay under it.

The libraries and fonts inside have [licences of their own](app/src/main/res/raw/licences.txt).
