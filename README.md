# G-frog Scan

A personal document scanner for Android, similar to CamScanner: it turns a phone photo of a page into a clean, flat PDF.

## How it works
- **Batch**: take as many pages as you want. When you're done you see them numbered in the order you took them, and you choose how to keep them. **PDF** makes one file with the pages in that order, saved in the app. **JPG** or **PNG** saves separate images to the gallery, in `Pictures/G-frog Scan/<name>/`, numbered 01, 02, 03…
- **Scan**: opens Google's on-device ML Kit Document Scanner. It finds the page edges and fixes the perspective. It has filters (auto-enhance, grayscale, black & white) and can remove shadows, stains and fingers. It can scan many pages in a row, and it can also import photos from the gallery (for example WhatsApp pictures).
- Each scan is saved as a PDF inside the app.
- **Tap** a scan to open it. Use **Share** to send it on WhatsApp, Drive, email and so on.
- The **⋮ menu** has Add pages (scans more pages onto the end of the PDF), Rename, Save to… (Downloads, Drive, an SD card…) and Delete.

Requirements: Android 10 or newer, with Google Play Services (almost every phone has it). The first scan downloads the scanner module through Play Services, so the phone needs internet for that one time.

## Build
```
JAVA_HOME=/opt/android-studio/jbr ./gradlew assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```
Or open the folder in Android Studio and press Run.

## Updates (GitHub + Obtainium)
1. Install **Obtainium** on your phone (from its GitHub page or F-Droid).
2. In Obtainium, tap **Add App** and paste this repo's GitHub URL.
3. To publish a new version from this computer, commit your changes, then run:
   ```
   ./release.sh 1.2 "What changed"
   ```
   This bumps the version, builds and signs the APK, and publishes a GitHub Release. Obtainium will notice it and offer the update.

## Signing key: BACK IT UP
`keystore/` holds the key that signs the app, plus its password. It is **not** in git.
Copy that folder somewhere safe, such as a USB drive or your cloud storage. If you lose it, your phone will refuse future updates, and you'd have to uninstall the app, which deletes the scans stored inside it.

## Install on your phone
1. On the phone, turn on Developer options → USB debugging, then plug it in.
2. `adb install -r G-frog-Scan.apk`

You can also copy the APK to the phone and open it there. Android will ask you to allow "install unknown apps".

## Code
- `app/src/main/java/com/gfrog/scan/MainActivity.kt`: the UI (Jetpack Compose) and the scanner launch
- `ScanStore.kt`: saving, listing, thumbnails, rename, delete and export
- `BatchSaveScreen.kt`: the batch review screen (PDF / JPG / PNG)
- `PdfMerger.kt`: "Add pages" (PdfBox-Android)
