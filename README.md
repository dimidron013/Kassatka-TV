<p align="center">
  <img src="./assets/kassatka-tv.svg" width="220" height="220" alt="Kassatka TV">
</p>

# Kassatka TV

[Русский](README.ru.md) · [Wake up with Rivendell](#wake-up-with-rivendell) · [Send a log](#send-a-diagnostic-log) · [Build guide](BUILD.md) · [Privacy and permissions](PRIVACY.md)

A home screen for Android TV and Google TV, optimized for remote-control navigation. Place six of your favorite apps on the home screen, set a background image or an animated weather scene, and access the control center via the area where the clock is displayed.

[**Download APK 3.143**](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.143/Kassatka-TV-3.143.apk) · [Watch the 28-second demo](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.125/Kassatka-TV-demo.mp4) · [All releases](https://github.com/dimidron013/Kassatka-TV/releases)

**Universal APK · Android 8.0+ · ARM32 / ARM64 / x86 / x86_64**

**Press ↓ on any favorite** to open All apps immediately. The small four-square icon below the row points the way. The first tile opens settings, and stars mark your pinned apps.

[![Home screen](media/home.png)](media/home.png)

Home on a Haier TV running 3.142. The top strip with the city is outside the frame. The gallery and video show earlier releases. The YouTube bounce and reflection in the video come from the HTML demo.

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
- Open Settings → System → Updates to check for updates. On Android 8.0 or 8.1 with Kassatka 3.125 or earlier, install the new APK over the existing app once.
- Firmware controls whether you can change the default launcher, override Home, remap remote keys or switch HDMI inputs. If the TV locks the default launcher, open Kassatka TV from the app list.
- Wi-Fi hardware is optional. Wired Ethernet is supported.

We checked the update to 3.143, the default Home and remote service indicators, and app visibility on a Haier MatrixTV AEL (Android 14) and a Xiaomi MiTV-MSSP1 (Android 9).

## Install

1. Download the signed APK from **Releases**. Use the accompanying `SHA256SUMS.txt` to check the file.
2. Open it on a device with Android 8.0 or later and confirm installation. Android may ask you to allow installs from your file manager.
3. Open Kassatka TV and choose a language. City detection is optional and approximate. You can enter a city manually.
4. Follow the setup guide to choose a default Home app where supported. You can also keep the existing Home app and open Kassatka TV from the app list.

## Default Home and app visibility

Open **Settings → System → Set as Home**. On means Android has confirmed Kassatka TV as the default. No data means the firmware did not report a default. If Android does not confirm the change after you press OK, follow the Home button guide. Mapping the button leaves the system default unchanged. Check the button service in **Remote**.

Some system utilities are hidden by default. To restore a tile, open **All apps → App visibility → Hidden**, select it and press **OK**. Hiding an app only affects the Kassatka TV catalog. Pinned apps stay in your favorites.

## Remote controls

| Action | Keys |
| --- | --- |
| Launch | Press OK |
| Pin, move or hide | Hold OK on an app |
| Open all apps | Press ↓ on a favorite. Back returns to the same tile |
| Open the control center | Press ↑ until you reach the switches next to the clock, then press OK. You may pass through suggestions or Continue watching |
| Open settings | Select the gear in the app grid or the first row of the control center |
| Return | Back |

After initial setup, a ten-second hint points to the control center next to the clock. The hint and the catalog shortcut follow your interface language.

Use the app visibility menu in the catalog to restore hidden apps. Hiding an app preserves its place in favorites. Settings, timers and HDMI are available from the control center.

Continue watching depends on what each provider makes available to Android TV. Download video screensavers separately in the catalog. Change the interface language in Settings → System → Language.

## Wake up with Rivendell

On compatible Haier TVs, the TV’s built-in timer wakes the screen from standby. Kassatka TV displays “Good morning” and starts Rivendell. The soundtrack fades in over ten seconds to the volume you selected.

1. In Android Accessibility settings, enable **Kassatka TV remote buttons** so the launcher can detect when the screen wakes.
2. Open **Settings → Screensaver → Screensaver catalog**. Download **Rivendell** with sound, then open its actions and select **Set as alarm**. Other scenes with audio work too.
3. Open **Control center → Sleep timer** to reach the timers panel. Move up to **Turn on TV** and set a wake time in the TV’s own menu.
4. Return to the panel, set **Alarm volume** above zero and select **Watch · Rivendell**. Check the TV’s system volume too. Press Back to close the video.

**Test the schedule.** Set a wake time a few minutes ahead and put the TV in standby. Kassatka TV checks the schedule when the screen wakes and allows up to two minutes for startup. On Haier, setting the alarm volume to Off disables the scene but leaves the TV’s wake schedule in place.

**Compatibility.** Automatic playback requires firmware that exposes the power-on schedule. Other TVs, including Xiaomi without a separate timer companion, may only support previews and system timers. A preview checks picture and sound. Test wake-up separately. The idle screensaver delay is independent of the alarm.

## Send a diagnostic log

1. On the Kassatka TV home screen, press **↓** and open **Settings → System → Diagnostic log**.
2. Review the entries and select **Send log**. On the confirmation screen, **Cancel** is selected by default. Press **→** to select **Send**, then press **OK**.
3. Wait for “Mail server accepted log № …” and save the report ID.

- **Empty log?** Repeat the action that caused the error and reopen the log.
- **Upload failed?** Check your internet connection. If **Retry** is available, select it and confirm again. If your TV has an email app, you can also use **Share…**.

Email support at <log_tv@kassatka.online>. Describe what happened and when, and include the report ID if available. Do not post the log in a public GitHub issue.

## Updates and data

The launcher checks both S3 and GitHub Releases and selects the highest `versionCode`. S3 wins a tie for identical releases. Conflicting APK metadata for one code blocks installation. An explicit null release on S3 pauses updates. If a download fails due to a network outage, the launcher can retry the same APK at the other host. Download and installation require user action. Manage automatic checks in Settings → System → Updates.

**Technical statistics are enabled by default.** Turn them off in Settings → System → Usage statistics. Sending a diagnostic report requires separate confirmation. [Read about data use](PRIVACY.md).

Project source code is available under the [GNU GPL v3](LICENSE). See [third-party notices and artwork](NOTICE.md).
