<p align="center">
  <img src="./assets/kassatka-tv.svg" width="220" height="220" alt="Kassatka TV">
</p>

# Kassatka TV

[Русский](README.ru.md) · [Build guide](BUILD.md) · [Privacy and permissions](PRIVACY.md)

A home screen for Android TV and Google TV, optimized for remote-control navigation. Place six of your favorite apps on the home screen, set a background image or an animated weather scene, and access the control center via the area where the clock is displayed.

[**Download APK 3.137**](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.137/Kassatka-TV-3.137.apk) · [Watch the 28-second demo](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.125/Kassatka-TV-demo.mp4) · [All releases](https://github.com/dimidron013/Kassatka-TV/releases)

**Universal APK · Android 8.0+ · ARM32 / ARM64 / x86 / x86_64**

One APK covers all four architectures. In 3.133, open settings from the first tile in All apps or the first row of the control center. Stars mark apps pinned to your home screen.

[![Home screen](media/home.png)](media/home.png)

The All apps screenshot is from a Haier TV running 3.127. The other screenshots show 3.123 and 3.124. The video uses the HTML demo for the YouTube bounce and reflection. Moscow is the sample weather location.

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

## Compatibility and limitations

- This APK is for Android TV and Google TV. It does not run on Android 7 or earlier, Samsung Tizen or LG webOS.
- Starting with 3.126, use Settings → System → Updates on Android 8.0 and later. On Android 8.0 or 8.1 with Kassatka 3.125 or earlier, install the new APK over the existing app once.
- Firmware controls whether you can change the default launcher, override Home, remap remote keys or switch HDMI inputs. If the TV locks the default launcher, open Kassatka TV from the app list.
- Wi-Fi hardware is optional. Wired Ethernet is supported.

Version 3.127 was tested on a Haier MatrixTV AEL (Android 14) and a Xiaomi MiTV-MSSP1 (Android 9).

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
| Open settings | Select the gear in the app grid or the first row of the control center |
| Return | Back |

After initial setup, a ten-second hint points to the control center next to the clock. The hint and the catalog shortcut follow your interface language.

Use the app visibility menu in the catalog to restore hidden apps. Hiding an app preserves its place in favorites. Settings, timers and HDMI are available from the control center.

Continue watching depends on what each provider makes available to Android TV. Download video screensavers separately in the catalog. Change the interface language in Settings → System → Language.

## Updates and data

From 3.133 the launcher checks both S3 and GitHub Releases and selects the highest `versionCode`. S3 wins a tie for identical releases. Conflicting APK metadata for one code blocks installation. An explicit null release on S3 pauses updates. If a download fails due to a network outage, the launcher can retry the same APK at the other host. Download and installation require user action. Manage automatic checks in Settings → System → Updates.

**Technical statistics are enabled by default.** Turn them off in Settings → System → Usage statistics. Sending a diagnostic report requires separate confirmation. [Read about data use](PRIVACY.md).

Project source code is available under the [GNU GPL v3](LICENSE). See [third-party notices and artwork](NOTICE.md).
