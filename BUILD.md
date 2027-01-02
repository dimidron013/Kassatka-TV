# Building Kassatka TV

This tree contains the Android launcher, version 4.35 (versionCode 216). A regular installation does not need a vendor companion, a backend checkout, account credentials or private signing files.

## Prerequisites

- JDK 17, Gradle 8.13 on PATH, Python 3.9 or later and Android SDK command-line tools.
- Install packages with `sdkmanager "platforms;android-34" "build-tools;35.0.0"`. Set `ANDROID_HOME` to your SDK directory.
- The first build needs access to Gradle plugins, Google Maven, Maven Central and Android platform images used by Robolectric. The checkout does not include a Gradle wrapper or vendored dependencies.

The process exit tests exercise Android 11 (API 30) as well as newer versions. To prepare all six pinned runtimes, run `python3 .github/robolectric.py /path/to/robolectric-jars` and set `ROBOLECTRIC_DIR` to that directory. The script reuses JARs whose SHA-256 matches and downloads any missing or damaged runtimes.

## Check and build

Run the following command at the root of the public Android checkout.

```sh
python3 tools/check_android.py --build
```

On Windows you can use `python`. If Gradle is outside PATH, set `GRADLE_BIN` to the executable. For an offline build, first populate the Gradle cache and point `ROBOLECTRIC_DIR` at a local directory with the required Robolectric Android JARs.

Before packaging, Gradle runs the release unit tests, JaCoCo coverage, lint, Android instrumentation test compilation, translation checks and host-side tests. The quality limits are in [android-quality.json](tools/android-quality.json). [Known lint warnings](tools/android-lint-known.json) are checked by location and rule. This checkout builds only `:app`.

| Result | Location |
| --- | --- |
| Unsigned APK | `app/build/outputs/apk/release/app-release-unsigned.apk` |
| Unit tests | `app/build/reports/tests/testReleaseUnitTest/index.html` |
| Coverage | `app/build/reports/jacoco/releaseCoverage/html/index.html` |
| Lint | `app/build/reports/lint-results-release.html` |

After a successful build, `python3 tools/check_android.py --check-signing-input` checks the current input and APK hashes against the local build record. Rebuild if either changed. Run instrumentation tests and physical remote checks separately.

The [Android workflow](.github/workflows/android-check.yml) runs the same build without signing credentials or publication access.

## Robolectric in GitHub Actions

Gradle manages the build dependencies. Robolectric uses a separate directory for its Android runtime JARs. Before the tests, the workflow checks each JAR against the [pinned SHA-256 values](.github/robolectric.py). Missing or damaged files are fetched from the Google mirror of Maven Central or Maven Central itself. If neither source provides the expected bytes, the build stops before the tests. Only the main branch saves this runtime cache.

The workflow sets `ORG_GRADLE_PROJECT_robolectricDir` for the build so Robolectric can run offline while Gradle can still fetch missing dependencies. When a test needs another SDK or Robolectric changes, update the runtime versions and verify their checksums. Editing the preparation script automatically changes the cache key.

To retest a compatible release using today's cache, open **Actions → Android TV checks and unsigned APK → Run workflow**, select **main**, and enter the existing tag (for example `v4.35`) in **release_tag**. The workflow prepares the runtimes first, then checks out the tag. The source revision step and artifact names identify the commit actually built. This does not move the tag or replace the published APK.

## Test installation

Build a debug APK with `gradle :app:assembleDebug` and use a spare device or emulator without an existing copy of the official app. The debug build uses the same application ID, `tv.nature.home`, with a different signature. Keep your existing installation and its data on your main TV.

Self-signed builds cannot use the official signing identity. Automatic updates and technical reporting point to the official endpoints in this tree. For experiments, disable both in Settings → System. An online Home screen can also download the default IPTV playlist for a new empty catalog. If you distribute a fork, configure your own service endpoints, update identity and data disclosures. Keep signing keys outside the repository.

## Release metadata

Keep `release.notes` in the stable `latest.json` within 300 UTF-16 code units on a single line, without control or formatting characters. Put longer explanations in the GitHub release description. Check the final JSON with the previous launcher’s `UpdateFeed.parse` before publishing. Both channels must describe the same APK, size and SHA-256. A malformed primary response blocks updates even if the mirror is valid.

## Сборка

Для публичной копии нужны JDK 17, Gradle 8.13, Python 3.9 или новее и Android SDK. Задайте `ANDROID_HOME`, установите пакеты SDK из раздела Prerequisites и выполните `python3 tools/check_android.py --build`. В Windows можно использовать `python`. Для первой сборки нужен доступ к репозиториям зависимостей.

Скрипт проверяет тесты, покрытие, предупреждения lint, переводы и компиляцию инструментальных тестов. Результат — неподписанный APK. Проверки на телевизоре выполняются отдельно. Для экспериментов используйте debug-сборку на отдельном устройстве или эмуляторе. У официального APK и локальной сборки один ID приложения, но разные ключи. Ключи храните вне репозитория.
