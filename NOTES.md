# Стоп-кран (app.stopkran) — своя одна-кнопка «остановить всё лишнее»

Путь: `~/Projects/stopkran`. Пакет `app.stopkran`, versionName 1.0 (debug-сборка, 64 КБ APK), minSdk 26, compile/target 36, Java 17, AGP 8.7.3, Gradle 8.10.2. Без рекламы, без интернета, без androidx (только Shizuku API).

## Зачем и что делает
- **Зачем Владу:** одной кнопкой (и плиткой в шторке) гасить все работающие в фоне приложения, кроме списка исключений, без ручного force-stop по настройкам.
- **Как:** UI-список всех launchable-приложений (кроме жёстко защищённых) с галочками «Не останавливать» (SharedPreferences `stopkran`, ключ `exceptions`), большая кнопка «СТОП ВСЁ», плитка QS «Стоп всё» (`StopTileService`). При нажатии приложение через **Shizuku** поднимает user service `StopService` (работает с shell UID 2000, без ограничений non-SDK API), получает запущенные пакеты через `ps -A -o NAME` (+ fallback `getRunningAppProcesses`), и для каждого **запущенного** целевого пакета (не в исключениях) вызывает `IActivityManager.forceStopPackage(pkg, 0)` (fallback `am force-stop`). Не-запущенные пакеты не трогаются, чтобы не ставить им `FLAG_STOPPED` и не ломать их будущие пуши.
- **Жёстко защищены (не показываются в списке и не останавливаются):** SystemUI, Settings, телефон, SMS (`com.google.android.apps.messaging`), лончер (текущий HOME + `com.android.launcher`), включённые IME (динамически), `com.coloros.alarmclock`, Bluetooth, NFC, networkstack, permissioncontroller, GMS/GSF/Play Services, `moe.shizuku.privileged.api`, сама апка, OPPO-ядро (subsys, exsystemservice, notificationmanager, wirelesssettings, security*). `com.android.vending` (Play Store) НЕ защищён — попадёт под стоп, если не отметить.
- **Доп. список «мусора»** (останавливается, если запущен): `com.heytap.htms`, `com.heytap.market`, `com.nearme.instant.platform`, `com.oplus.pantanal.ums`, `com.oplus.cosa`.

## Файлы
- `app/src/main/java/app/stopkran/MainActivity.java` — UI, список, исключения, запрос прав Shizuku, результат «Остановлено N · освобождено ~X МБ».
- `app/src/main/java/app/stopkran/StopEngine.java` — клиент Shizuku: проверка прав, `bindUserService`, вызов `stopPackages`, `unbindUserService(..., true)`.
- `app/src/main/java/app/stopkran/StopService.java` — user service (shell UID): reflection `ServiceManager.getService("activity")` → `IActivityManager$Stub.asInterface` → `forceStopPackage`.
- `app/src/main/java/app/stopkran/TargetBuilder.java` — список launchable-приложений, защищённые пакеты, цели.
- `app/src/main/java/app/stopkran/StopTileService.java` — плитка QS.
- `app/src/main/aidl/app/stopkran/IStopService.aidl` — `destroy()=16777114`, `uid()`, `stopPackages(String[], int)`.
- `app/src/main/res/layout/activity_main.xml` — тёмный редакционный UI: serif-заголовок, accent #D9C5A0, фон #0B0D0E, внешний `fitsSystemWindows=true` + внутренний LinearLayout с padding 24dp (иначе fitsSystemWindows затирает padding — левый край текста обрезался).

## Сборка/установка
```
cd ~/Projects/stopkran
JAVA_HOME=/home/user/toolchains/jdk21 ANDROID_HOME=/home/user/Android/Sdk ./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
(системный Java 27 не подходит Gradle 8.10.2 — `Unsupported class file major version`; брать `/home/user/toolchains/jdk21`.)

## Shizuku на ColorOS 17 / Android 17 (текущая настройка)
- Установлен **Shizuku-Next 14.0.47-next** (`moe.shizuku.privileged.api`, APK `~/tmp/shizuku-next.apk`, 7,5 МБ) — форк, потому что официальный Shizuku на Android 17 не работает (RikkaApps/Shizuku #2700, #2873).
- **Запуск сервера по USB ADB** (из Shizuku-Next → «Другие способы запуска» → «Запуск с компьютера» приложение показывает команду):
  `adb shell /data/app/~~vygK4G3LIlZmUWhyf5RM9g==/moe.shizuku.privileged.api-O91tT6a9XYsjwdUy81gmDw==/lib/arm64/libshizuku.so`
  (путь меняется после переустановки Shizuku; проверять `ps -A | grep shizuku_server` → процесс `shell`).
- **Ограничение ColorOS 17 «Права ADB ограничены»:** без снятия Shizuku не даёт выдать разрешение нашей апке. Лечится включением скрытого пункта Developer Options **«Disable system optimization»** (ColorOS 17-переименование «Disable permission monitoring»; виден только при английском языке):
  1) `adb shell cmd locale set-app-locales com.android.settings --locales en-US` (временно английский только для Настроек, не для всей системы);
  2) `am start -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS`, проскроллить вниз до «Disable system optimization», включить → в диалоге «Proceed with caution» нажать **«Turn on anyway»**;
  3) вернуть локаль: `adb shell cmd locale set-app-locales com.android.settings --user 0` (проверено `get-app-locales` = []); перезапустить Shizuku (команда выше).
  Включение переключателя оставляет его включённым и при русском языке. Система предупреждает: выше расход батареи, возможны проблемы с дисплеем/UI и снижение защиты. Без него Shizuku показывал «Shizuku: Права ADB ограничены» и стоп не работал.
- После включения + рестарта сервера Shizuku разрешение нашей апке выдалось (RequestPermissionActivity), статус «Shizuku работает · доступ выдан». После ребута телефона **Shizuku останавливается** — запускать заново (Shizuku-Next → Start/Запуск с компьютера или беспроводная отладка). Авто-старт при загрузке не настраивали (нужна пара wireless debugging + `WRITE_SECURE_SETTINGS`).

## Проверено на телефоне (24.12.2026 ~23:50–23:54)
- Первый стоп: `stop result: OK|9|com.coloros.calculator,app.breath,com.heytap.market,com.google.android.apps.nbu.files,org.telegram.messenger,com.heytap.htms,com.nearme.instant.platform,com.oplus.pantanal.ums,com.oplus.cosa`, в UI «Остановлено 9 приложений · освобождено ~190 МБ».
- Исключения: отмечены `org.telegram.messenger` и `com.brave.browser`; открыты Brave + Калькулятор; стоп → `OK|2|com.coloros.calculator,com.heytap.htms`, Brave и его zygote/sandbox-процессы живы, Калькулятор убит; результат в UI «Остановлено 2 приложения».
- Плитка: `adb shell cmd statusbar add-tile app.stopkran/.StopTileService`; `cmd statusbar click-tile app.stopkran/.StopTileService` из Калькулятора → `OK|2|com.coloros.calculator,com.heytap.htms`, Brave жив. Плитка добавлена в шторку.
- UI-фиксы в процессе: (1) падение `getInsetsController()` до `setContentView` → `applyWindowStyle()` перенесён после `setContentView`; (2) `fitsSystemWindows=true` съедал padding → обёртка + внутренний контейнер; (3) тёмный статус-бар → `WindowInsetsController.setSystemBarsAppearance(0, LIGHT_*)` + цвета бара.
- Итог: `StopKran` user service коннектится/дисконнектится чисто, логов ошибок нет.

## Релиз 1.0 и GitHub (25.12.2026)
- **Английский/русский UI:** строки вынесены в `res/values/strings.xml` (English default) и `res/values-ru/strings.xml` (русский); `res/xml/locales_config.xml` + `android:localeConfig` (можно менять язык приложения в системных настройках). Проверено: `cmd locale set-app-locales app.stopkran --locales en-US` → весь UI и диалог помощи на английском; сброс локали → русский.
- **Проверка Shizuku/ссылки:** `isShizukuInstalled()` (PackageManager); если Shizuku не установлен — статус «Shizuku не установлен — нажми, чтобы скачать» и кнопка открывает `https://github.com/rushiranpise/Shizuku-Next/releases/latest` (ACTION_VIEW через браузер, INTERNET-разрешение не нужно). Если установлен, но не запущен — статус открывает Shizuku (`getLaunchIntentForPackage`). Добавлена ссылка «Как настроить Shizuku для своего телефона?» → AlertDialog с инструкцией: ColorOS 17 «Disable system optimization» (через en-US для Settings), Xiaomi «USB debugging (Security settings)», Samsung/Pixel — достаточно USB debugging, после ребута Shizuku запускать заново, остановленные приложения не получают пуши.
- **Релизная подпись:** keystore `~/.config/stopkran/stopkran-release.jks` (RSA 4096, alias `stopkran`, 10000 дней), пароли в `~/Projects/stopkran/keystore.properties` (chmod 600, в .gitignore), пример `keystore.properties.example`; `app/build.gradle` читает `keystore.properties` и подписывает release. `scripts/build-release.sh` собирает `app/build/outputs/apk/release/app-release.apk` (62 704 байт, v2-подпись) и печатает SHA-256: `eb2fc19a513fe995cec53c264e799ac4a85dca100faf3974e5f51695edd6a567`. Сборка детерминированная (повторный запуск дал тот же SHA-256). Debug-версия удалена (`adb uninstall`), установлена release; данные/исключения сброшены — заново отмечены Telegram и Brave (через UI, с скрытием клавиатуры перед тапом по чекбоксу: тап по строке под открытой IME попадал в клавиатуру).
- **Тесты release:** Shizuku разрешение выдано автоматически после запроса; стоп в English UI: «Stopped 5 apps · freed ~39 MB»; диалог помощи отображается; в русском UI: «Остановлено 2 приложения · освобождено ~10 МБ», Brave (исключение) жив, Калькулятор остановлен.
- **GitHub:** репозиторий публичный https://github.com/ja11foreve/stopkran (GPL-3.0-or-later, topics: android, shizuku, force-stop, debloat, oppo, coloros, adb), ветка `main`, README (English + кратко по-русски), LICENSE, `.gitignore` (keystore.properties, *.jks, build/ не коммитятся). Коммит `Stop Kran 1.0: one-tap force-stop via Shizuku`. Релиз **v1.0**: https://github.com/ja11foreve/stopkran/releases/tag/v1.0, ассет `stopkran-1.0.apk` (62 704 байта) — HTTP 200, скачивается.
- Локальный git config: user.name `ja11foreve`, user.email `ja11foreve@gmail.com`; remote `origin` = https://github.com/ja11foreve/stopkran.git.

## Нюансы/ограничения
- Force-stop переводит приложение в stopped state: пуши/будильники не приходят, пока не откроешь вручную; поэтому Telegram/Viber/банки/будильник — в исключения (сейчас Telegram и Brave отмечены; Brave можно снять, если не нужен).
- `htms`/`market`/`nearme.instant`/`cosа` после стопа могут перезапуститься системой (bind/start от system/launcher) — это не баг апки.
- Не отключать «Disable system optimization», пока нужен Shizuku (иначе снова «Права ADB ограничены»).
- Откат: `adb uninstall app.stopkran`; при желании `adb uninstall moe.shizuku.privileged.api`; выключить «Disable system optimization» в Developer Options; плитку убрать в редакторе шторки.
- APK: `~/Projects/stopkran/app/build/outputs/apk/debug/app-debug.apk`.
