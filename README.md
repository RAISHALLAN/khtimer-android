# KH Timer Control (Android)

A small Android app that displays the KH Timer control page (from the
`kiosk-timer` PC app) full-screen on a tablet, so it can be used to
start/stop/adjust the meeting timer without needing a browser.

## What it does
- On first launch, asks for the address of the kiosk-timer PC app's
  control page (e.g. `http://192.168.x.x:8099/control.html`) and saves it.
- Loads that page in a WebView and keeps it full-screen.
- If the page fails to load (PC off, Wi-Fi drop, etc.) it retries
  automatically in the background rather than showing an error.
- Auto-launches on device boot once it's been opened manually at least once.
- Long-press the screen to briefly reveal the "change saved address" link.

## Build
Requires Android Studio / Gradle with the Android SDK installed.

```
./gradlew assembleRelease
```
The APK is produced under `app/build/outputs/apk/release/`.

## Project structure
- `app/src/main/java/com/raish/khtimer/MainActivity.java` — the single
  Activity: WebView setup, address persistence, silent retry logic.
- `app/src/main/java/com/raish/khtimer/BootReceiver.java` — relaunches
  the app automatically after the device reboots.
- `app/src/main/AndroidManifest.xml` — permissions and boot receiver.
