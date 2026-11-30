# Force Landscape (Android)

Forces landscape system-wide, including on the Phone Link mirror on your PC. It works by holding
an invisible overlay window that requests landscape, the same trick used by "Rotation Control".

## Build the APK (pick one)

**A. GitHub, no install needed**
1. Create a new repo on GitHub and upload this folder, including `.github/`.
2. The Actions tab builds it automatically. You can also run **Build APK** by hand with "Run workflow".
3. Open the finished run, then download **ForceLandscape-apk** from Artifacts. You get `app-debug.apk`.

**B. Android Studio**
Open this folder, let Gradle sync, then use Build > Build APK(s).

## Install & use
1. Copy `app-debug.apk` to the phone and open it (allow "Install unknown apps" if prompted).
2. Open **Force Landscape**, then tap **Grant "Display over other apps"** and turn it on.
3. Tap **Landscape (auto-flip)**. Phone Link's mirror goes landscape.
4. **STOP** (in the app or in the notification) brings back normal rotation.
5. Optional: add the **Landscape** Quick Settings tile for one-tap toggling.

Requires Android 8.0+. Apps that hard-lock themselves to portrait are overridden in most cases.
Some tablets and foldables running Android 16 may ignore orientation requests on large screens.
