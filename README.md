# Stop Kran

One-tap Android app that force-stops everything running in the background — except the apps you whitelist.

It is a tiny (~160 KB, including an embedded OFL font and icon assets), ad-free, internet-free app. It does not use root. Instead it talks to [Shizuku](https://github.com/RikkaApps/Shizuku) (an open-source ADB privilege bridge): a small user service runs with the shell UID and calls Android's `IActivityManager.forceStopPackage()`, the same operation as `adb shell am force-stop`.

## Features

- Big **STOP ALL** button with a per-app **DO NOT STOP** whitelist (saved locally).
- **Monitor** screen: free/total RAM, swap, RSS memory per running app (“who eats memory”), exception/protected marks, short battery status. Tap an app — open its system settings. Refreshes every 5 s only while the screen is open; shows RAM and battery without Shizuku.
- Quick Settings tile **Stop all** — one tap from the notification shade.
- **2×1 home screen widget** “Аварийный щит”: graphite plate with a yellow/black hazard band and Onest Black `СТОП / ВСЁ`. One tap stops apps without opening the app, vibrates for 30 ms and flips the whole plate to safety yellow with a large black count and `ОСТАНОВЛЕНО` for 4 s, then restores. Uses the same targets, exceptions and protected list; if Shizuku is not running it shows `! / НЕТ SHIZUKU`. No periodic widget updates.
- Stops only *currently running* target apps, so non-running apps keep their alarms and pushes.
- Protects critical packages automatically: SystemUI, Settings, Phone, SMS, launcher, current keyboard(s), alarm clock, Bluetooth, NFC, network stack, Google Play Services and Shizuku itself.
- Also stops common OPPO/OnePlus leftovers if present (`com.heytap.htms`, `com.heytap.market`, `com.nearme.instant.platform`, `com.oplus.pantanal.ums`, `com.oplus.cosa`); they are simply skipped on other phones.
- Checks whether Shizuku is installed; if not, the status line opens the download page.
- Built-in short OEM setup guide (ColorOS 17, HyperOS/MIUI, Samsung/Pixel/other).
- English and Russian UI (Android per-app language is supported).
- No INTERNET permission, no ads, no analytics. The only normal permission is `VIBRATE` for short widget feedback.

## Requirements

- Android 8.0+ (API 26), tested on Android 17 / ColorOS 17 (OPPO A5 Pro, CPH2711).
- [Shizuku](https://shizuku.rikka.app/) installed and running with ADB (wireless debugging or USB). On Android 17 use the Shizuku-Next fork: <https://github.com/rushiranpise/Shizuku-Next/releases/latest> (the official Shizuku currently fails to start on Android 17, see RikkaApps/Shizuku#2700).

## Setup Shizuku

1. Install Shizuku / Shizuku-Next.
2. Enable **Developer options → USB debugging** (and **Wireless debugging** if you want to start Shizuku without a PC).
3. Start Shizuku:
   - from a PC: connect USB, then in Shizuku open **Other ways to start → Start from computer** and run the copied `adb shell .../libshizuku.so` command; or
   - from the phone: use Wireless debugging pairing in Shizuku.
4. Open **Stop Kran**, allow Shizuku access when asked, mark apps to keep, press **STOP ALL** (or add the Quick Settings tile “Stop all”).

### OEM notes

| Phone | Developer options setting |
|---|---|
| OPPO / OnePlus / realme (ColorOS 17) | Enable **Disable system optimization** (rename of “Disable permission monitoring”; hidden in non-English UI). Temporarily set the Settings app to English or run `adb shell cmd locale set-app-locales com.android.settings --locales en-US`, enable the switch, confirm **Turn on anyway**, then restore the locale (`adb shell cmd locale set-app-locales com.android.settings --user 0`). This lets Shizuku grant ADB permissions. System warns about higher battery use, possible display/UI issues and reduced security protections. |
| Xiaomi / POCO (HyperOS, MIUI) | Enable **USB debugging (Security settings)** — a separate toggle from USB debugging. |
| Samsung / Pixel / other | USB debugging is enough. |
| All | After a reboot Shizuku stops; start it again (wireless debugging or PC). |

Shizuku can grant a permission to this app automatically or ask via a Shizuku dialog. If you see “Shizuku: ADB permissions restricted”, apply the OEM note above and restart Shizuku.

## How the stop works

1. The app builds the target list from launchable apps minus:
   - permanently protected packages,
   - apps marked **DO NOT STOP**,
   - plus the optional OPPO leftover list.
2. Through `Shizuku.bindUserService()` it starts `StopService` as a Shizuku user service (UID 2000 = `shell`, no hidden-API restrictions).
3. Inside the user service it lists running packages (`ps -A -o NAME`, with `getRunningAppProcesses()` fallback) and calls `IActivityManager.forceStopPackage(pkg, 0)` for each running target (fallback: `am force-stop --user 0 pkg`).
4. The app reports how many apps were stopped and the approximate freed memory.

## Important behavior

- `force-stop` puts an app in Android's **stopped** state: it will not receive push notifications, broadcasts or alarms until you open it manually. Keep messengers, banks, VPN, alarm clock and anything that must notify you in **DO NOT STOP**.
- Force-stopping system-bound leftovers (`com.heytap.htms`, `com.oplus.pantanal.ums`, `com.oplus.cosa`, etc.) may be undone by the system, which can restart them via bindings. User apps stay stopped until you open them or reboot.
- Only running packages are targeted; non-running apps are not marked stopped.
- Root not required. The app is not affiliated with Google or OPPO.

## Build

Requirements: JDK 17+ (JDK 21 recommended), Android SDK with platform 36 (compileSdk 36, build-tools 36).

```bash
cp keystore.properties.example keystore.properties   # edit: own keystore path/passwords
JAVA_HOME=/path/to/jdk21 ANDROID_HOME=/path/to/Android/Sdk ./gradlew :app:assembleRelease
```

Or use `scripts/build-release.sh` (override `JAVA_HOME` / `ANDROID_HOME` env vars). The signed APK is written to `app/build/outputs/apk/release/app-release.apk`; the script prints its SHA-256.

`keystore.properties`, `*.jks` and build outputs are git-ignored. The release keystore is never committed.

## Install

Download `stopkran-1.1.apk` from [Releases](../../releases) and install it (allow installation from unknown sources). Or install over ADB:

```bash
adb install -r stopkran-1.1.apk
```

Add the Quick Settings tile: open the notification shade, tap edit, drag **Stop all** into your tiles (or `adb shell cmd statusbar add-tile app.stopkran/.StopTileService`).

## Uninstall

```bash
adb uninstall app.stopkran
adb uninstall moe.shizuku.privileged.api   # optional: remove Shizuku too
```

## Privacy

The app declares no INTERNET permission. Exceptions and settings are stored only in its private SharedPreferences (`stopkran`). The only external intents are opening the Shizuku download page or the Shizuku app.

## License and credits

Licensed under GPL-3.0-or-later (see [LICENSE](LICENSE)).

- Uses [Shizuku API](https://github.com/RikkaApps/Shizuku-API) (Apache-2.0) by Rikka.
- [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next) fork for Android 17 wireless debugging support is installed separately, not bundled.
- Font: [Onest](https://github.com/simpals/onest) (SIL Open Font License 1.1, © The Onest Project Authors), subset for Latin + Cyrillic and bundled under `res/font`.
- Icon glyph: [Phosphor Icons](https://github.com/phosphor-icons/core) `hand-palm` (MIT, © 2023 Phosphor Icons), adapted as adaptive launcher foreground/monochrome and Quick Settings tile; license texts in `licenses/` and inside the APK.
- Visual research: Android [adaptive icons](https://developer.android.com/develop/ui/views/launch/icon_design_adaptive), [widget quality guide](https://developer.android.com/design/ui/mobile/guides/widgets/widget_quality_guide), [open-source icon sets 2026](https://hugeicons.com/blog/development/best-open-source-icon-libraries).

## По-русски кратко

«Стоп-кран» — кнопка «СТОП ВСЁ» и плитка в шторке: останавливает все запущенные приложения, кроме отмеченных в «Не останавливать». Работает через Shizuku (ADB-права, без root). Подробности по установке Shizuku для ColorOS 17 / Xiaomi / Samsung — в меню «Как настроить Shizuku для своего телефона?» внутри приложения. Остановленные приложения не получают уведомления, пока их не открыть — поэтому мессенджеры и будильник добавляйте в исключения.
