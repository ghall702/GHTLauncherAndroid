# GHT Learn — launcher

**A locked-down, child-friendly home screen for George Hall Tuition learning tablets.**

It shows only approved apps as big, friendly tiles. The Amazon Appstore, the Silk
browser and Settings are never shown. A grown-up reaches Wi-Fi and the full settings
through a PIN-gated menu — **long-press the "Let's Learn!" title**.

## Approved apps

Edit `ALLOW_LIST` in
[`HomeActivity.kt`](app/src/main/java/com/georgehalltuition/launcher/HomeActivity.kt).
An app is shown only if it is both on the list and installed. Currently:
George Hall Library, GHT Learning Browser, GHT Apps store, Moodle, Aegis.

## Parent PIN

Default PIN is `1974`, changeable from the parent menu. **Change it before handing
tablets out.** It is stored only as a salted SHA-256 hash in the app's private prefs.

## Build

Pure JVM/Kotlin app with **no native libraries**, so one APK runs on every tablet,
32-bit (armeabi-v7a) Fire tablets included. Every push to `main` builds a debug APK
(Actions artifact); pushing a `v*` tag also publishes it as a release, which the GHT
Apps store can distribute. Add signing secrets later for a stable release key.

## What a stock launcher can and cannot do

This replaces the home screen and hides Amazon's apps. On stock Fire OS it is **not**
the device owner, so it cannot stop a determined user from opening another app by other
routes, nor lock the device into a single app (kiosk mode). For a hard lock you still
need the device's own controls, device-owner mode, or a custom ROM. See the project
notes for the trade-offs.
