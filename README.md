# G-frog Scan

A personal document scanner for Android, similar to CamScanner: it turns a phone photo of a page into a clean, flat PDF.

## How it works
- **Scan**: opens G-frog's own camera. It uses a **manual shutter**, so nothing is captured until you tap the button. While you aim, the page outline is highlighted live. Take as many pages as you want; the counter shows how many you have.
- **Done**: shows all your pages, numbered in the order you took them. **+ Add page** goes back to the camera and keeps everything you've taken. Tap a page to edit it:
  - **Corners**: drag the four corners. A magnifier helps you place them exactly. **Auto detect** finds the page again, and **Whole photo** uses the entire picture.
  - **Look**: filters are Magic (removes shadows, white paper), Original, Gray and B&W (also removes graph-paper grid lines). You can also rotate the page, move it earlier or later, or delete it.
- **Save**: give it a name and keep it as **PDF** (one file, in the app, pages in order), **JPG** or **PNG** (one image per page, in `Pictures/G-frog Scan/<name>/` in your gallery).
- **Import** (gallery button): run photos you already have, such as WhatsApp pictures, through the same cleanup.
- **In the list**: tap a scan to open it, or use Share. The ⋮ menu has Add pages, Rename, Save to… and Delete.
- **Updates**: the app checks GitHub when it opens, at most every 12 hours. You can also use ⋮ → Check for updates. It downloads the new version and opens Android's installer.

Everything runs on the phone and needs no Google services: CameraX for the camera, OpenCV for edge detection and cleanup, and PdfBox for building PDFs. It needs Android 10 or newer.

## Build
```
JAVA_HOME=/opt/android-studio/jbr ./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```
Or open the folder in Android Studio and press Run.

## Publishing an update
G-frog checks this repo's GitHub Releases by itself, and Obtainium works too. To publish a new version, commit your changes, then run:
```
./release.sh 1.3 "What changed"
```
This bumps the version, builds and signs the APK, and publishes a GitHub Release. The app will show an "update ready" banner.

To test a release build on the PC emulator (which isn't ARM): `./gradlew assembleRelease -PwithX86`.

## Signing key: BACK IT UP
`keystore/` holds the key that signs the app, plus its password. It is **not** in git.
Copy that folder somewhere safe, such as a USB drive or your cloud storage. If you lose it, your phone will refuse future updates, and you'd have to uninstall the app, which deletes the scans stored inside it.

## Install on your phone
1. On the phone, turn on Developer options → USB debugging, then plug it in.
2. `adb install -r G-frog-Scan.apk`

You can also copy the APK to the phone and open it there. Android will ask you to allow "install unknown apps".

## Code
- `MainActivity.kt`: navigation, the scan list, rename/delete, the update banner
- `CameraScreen.kt`: manual-shutter camera with the live page outline
- `ReviewScreen.kt`: pages in order, Add page, the Save panel (PDF / JPG / PNG)
- `EditPageScreen.kt`: corner editor with magnifier, filters, rotate, reorder
- `DocDetector.kt`: page edge detection (OpenCV)
- `PageProcessor.kt`: straightening and the cleanup filters
- `ScanSession.kt`: the pages of the scan in progress
- `ScanStore.kt`: building PDFs, saving to the gallery, rename, delete, export
- `Updater.kt`: checks GitHub Releases, downloads and installs updates
- `Ui.kt`: theme, slide-up panels, the hopping frog, the "Saved!" animation
