# Building Kassatka TV

This tree contains the Android launcher. A regular installation does not need a vendor companion, a backend checkout, account credentials or private signing files.

## Prerequisites

- JDK 17, Gradle 8.13 on PATH and Android SDK command-line tools.
- Install packages with `sdkmanager "platforms;android-34" "build-tools;35.0.0"`. Set `ANDROID_HOME` to your SDK directory.
- The first build needs access to Gradle plugins, Google Maven, Maven Central and Android platform images used by Robolectric. The checkout does not include a Gradle wrapper or vendored dependencies.

## Check and build

From the repository root run

```sh
gradle --no-daemon :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

Unit test reports are in `app/build/reports/tests/testDebugUnitTest/`. The lint report is in `app/build/reports/lint-results-release.html`. The output at `app/build/outputs/apk/release/app-release-unsigned.apk` requires signing before installation. Android instrumentation tests and physical remote checks are separate.

A maintainer can run the same checks from Actions using the manual Android workflow. It only creates a temporary unsigned artifact. No signing credentials, APK publication or access to the update bucket are needed.

## Test installation

Build a debug APK with `gradle :app:assembleDebug` and use a spare device or emulator without an existing copy of the official app. The debug build uses the same application ID, `tv.nature.home`, with a different signature. Keep your existing installation and its data on your main TV.

Self-signed builds cannot use the official signing identity. Automatic updates and technical reporting point to the official endpoints in this tree. For experiments, disable both in Settings → System. If you distribute a fork, configure your own service endpoints, update identity and data disclosures. Keep signing keys outside the repository.

## Сборка

Установите JDK 17, Gradle 8.13 и Android SDK. Задайте `ANDROID_HOME`. Установите пакеты SDK и запустите команду проверки из раздела выше. Полученный release APK не подписан. Для проверки используйте debug-сборку на отдельном устройстве или эмуляторе. У официального APK и локальной сборки один ID приложения, но разные ключи. Для экспериментов отключите автопроверку обновлений и статистику в «Настройки → Система».
