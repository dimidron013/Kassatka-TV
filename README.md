<p align="center">
  <img src="./assets/kassatka-tv.svg" width="220" height="220" alt="Kassatka TV">
</p>

# Kassatka TV

[Русский](README.ru.md) · [Build guide](BUILD.md) · [Privacy and permissions](PRIVACY.md)

A remote-first home screen for Android TV and Google TV. Keep six favorites next to the app catalog, set a wallpaper or a weather scene, and reach the control center from the clock area.

[**Download APK 3.125**](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.125/Kassatka-TV-3.125.apk) · [Watch the 28-second demo](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.125/Kassatka-TV-demo.mp4) · [All releases](https://github.com/dimidron013/Kassatka-TV/releases)

[![Home screen](media/home.png)](media/home.png)

Captured on a Haier TV running 3.123 and 3.124. The video uses the HTML demo for the YouTube bounce and reflection. Moscow is the sample weather location.

<details>
<summary>Explore six more screenshots</summary>

| **Lampa picks** | **YouTube suggestions** |
| :---: | :---: |
| [![Lampa picks](media/lampa.png)](media/lampa.png) | [![YouTube suggestions](media/youtube.png)](media/youtube.png) |
| **App shortcuts** | **All apps** |
| [![App shortcuts](media/actions.png)](media/actions.png) | [![All apps](media/apps.png)](media/apps.png) |
| **Control center** | **Screensavers** |
| [![Control center](media/controls.png)](media/controls.png) | [![Screensavers](media/scenes.png)](media/scenes.png) |

</details>

## Install

1. Download the signed APK from **Releases**. Use the accompanying `SHA256SUMS.txt` to check the file.
2. Open it on a device with Android 8.0 or later and confirm installation. Android may ask you to allow installs from your file manager.
3. Open Kassatka TV and choose a language. City detection is optional and approximate. You can enter a city manually.
4. Follow the setup guide to choose a default Home app where supported. You can also keep the existing Home app and open Kassatka TV from the app list.

## Remote controls

| Action | Keys |
| --- | --- |
| Launch | Press OK |
| Pin, move or hide | Hold OK on an app |
| Open all apps | Press ↓ from a favorite, then OK on the four-square tile |
| Open the control center | Press ↑ from the four-square tile, then OK on the switches |
| Return | Back |

Use the app visibility menu in the catalog to restore hidden apps. Hiding an app preserves its place in favorites. Settings, timers and HDMI are available from the control center. HDMI, Home and key remapping support depend on the TV firmware.

Continue watching depends on what each provider makes available to Android TV. Download video screensavers separately in the catalog. Change the interface language in Settings → System → Language.

## Updates and data

Official builds check the Kassatka download service for updates. Download and installation require user action. Manage automatic checks in Settings → System → Updates.

**Technical statistics are enabled by default.** Turn them off in Settings → System → Usage statistics. Sending a diagnostic report requires separate confirmation. [Read about data use](PRIVACY.md).

Project source code is available under the [GNU GPL v3](LICENSE). See [third-party notices and artwork](NOTICE.md).
