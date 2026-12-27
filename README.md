<p align="center">
  <img src="assets/dolphins.svg" width="118" height="118" alt="">
</p>

<h1 align="center">Kassatka TV</h1>

<p align="center">
  <a href="README.ru.md"><strong>Русский</strong></a> ·
  <a href="#install">Install</a> ·
  <a href="#remote-controls">Remote controls</a> ·
  <a href="#send-a-diagnostic-log">Support</a>
</p>

<p align="center">
  A home screen for <strong>Android TV and Google TV</strong> with live wallpapers.<br>Pin up to six favorites and press <kbd>↓</kbd> to see all your apps.
</p>

<p align="center">
  <a href="https://github.com/dimidron013/Kassatka-TV/releases/download/v3.148/Kassatka-TV-3.148.apk"><img src="media/download.svg" width="218" height="48" alt="Download APK 3.148"></a><br>
  <strong>3.148</strong> · Android 8.0+
</p>

<p align="center">
  <a href="https://github.com/dimidron013/Kassatka-TV/raw/refs/heads/main/media/kassatka-tv.mp4">Watch the 16-second tour</a> ·
  <a href="https://github.com/dimidron013/Kassatka-TV/releases">All releases</a>
</p>

[![Home screen with six favorites and the All apps icon below the row](media/home.png)](media/home.png)

**[New in 3.148](https://github.com/dimidron013/Kassatka-TV/releases/tag/v3.148)** · The catalog reuses recently displayed banners. The first row has room for the launch animation, and returning from an app restores focus to its tile.

## Features

- **Favorites.** Hold **OK** on an app to pin it or move it along the row. A star marks each favorite in All apps.
- **Continue watching.** Pick up a film or series from the home screen. Recommendations depend on what each streaming app shares with Android TV.
- **Wallpapers and screensavers.** Choose a photo, a live wallpaper or a landscape that changes with the weather. Download video screensavers from the catalog.
- **Control center.** Select the switches next to the clock to reach settings, timers and HDMI inputs.
- **[Wake up with Rivendell](#wake-up-with-rivendell).** On compatible TVs, a scene starts when the TV wakes up and the sound fades in.

<details>
<summary><strong>Gallery</strong> · 4 screenshots</summary>

| All apps | Screensaver catalog |
| :---: | :---: |
| [![Apps and the settings tile](media/apps.png)](media/apps.png) | [![Choosing a video screensaver](media/scenes.png)](media/scenes.png) |
| **Default home screen** | **Remote settings** |
| [![System settings and default launcher status](media/system.png)](media/system.png) | [![Remote service status and Home button settings](media/remote.png)](media/remote.png) |

</details>

## Install

1. [Download the universal APK](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.148/Kassatka-TV-3.148.apk) and open it on your TV. If Android asks for permission, allow your file manager to install the app.
2. Install and open **Kassatka TV**. Choose a language. You can skip weather setup.
3. Follow the prompts to set Kassatka TV as your default home screen. You can also keep your current home screen and open Kassatka TV from the app list.

**Updates** are available under **Settings → System → Updates**. You confirm each download and installation. If you have version 3.125 or earlier on Android 8.0 or 8.1, install the new APK over the existing app once.

### Compatibility

- **Android TV and Google TV** running Android 8.0 or later. One APK covers ARM32, ARM64, x86 and x86_64. Connect via Wi-Fi or Ethernet.
- Compatible models include Haier MatrixTV AEL (Android 14) and Xiaomi MiTV-MSSP1 (Android 9).
- Your TV’s firmware determines whether you can change the default launcher, remap remote buttons or switch HDMI inputs. Samsung Tizen and LG webOS are unsupported.

## Remote controls

| Action | Remote |
| --- | --- |
| Launch an app | Press <kbd>OK</kbd> |
| Pin, move or hide an app | Hold <kbd>OK</kbd> |
| Open All apps | Press <kbd>↓</kbd> on any favorite |
| Return to the same favorite | Press <kbd>Back</kbd> in All apps |
| Open the control center | Press <kbd>↑</kbd> until you reach the switches next to the clock, then press <kbd>OK</kbd> |
| Open settings | Select the first tile in All apps or the first row in the control center |

**Restore a hidden app.** Some system utilities are hidden by default. Go to **All apps → App visibility → Hidden**, select a tile and press **OK**. Hiding an app only affects the catalog. Pinned apps stay on your home screen.

**Change the language.** Open **Settings → System → Language**.

<details>
<summary><strong>Set the default home screen and configure the Home button</strong></summary>

Open **Settings → System → Set as Home**. **On** means Android has confirmed Kassatka TV as the default. **Off** means another launcher is selected. **No data** means the firmware did not report a default.

If Android does not confirm the change after you press **OK**, follow the **Home** button guide. Mapping the button leaves the system default unchanged. You can check the button service under **Remote**.

</details>

## Wake up with Rivendell

On compatible Haier TVs, the built-in timer wakes the TV from standby. Kassatka TV displays “Good morning” and starts your chosen scene. The soundtrack fades in over ten seconds to the volume you set.

<details>
<summary><strong>Set up the alarm</strong></summary>

1. In Android Accessibility settings, enable **Kassatka TV remote buttons** so the app can detect when the screen wakes.
2. Open **Settings → Screensaver → Screensaver catalog**. Download **Rivendell** or another scene with sound. Open its menu and select **Set as alarm**.
3. Go to **Control center → Sleep timer**. Move up to **Turn on TV** and set a wake time in the TV’s own menu.
4. Return to the panel, set **Alarm volume** above zero and select **Watch · Rivendell**. Check the TV’s volume too. Press **Back** to close the preview.

**If the scene does not play**, set a wake time a few minutes ahead and put the TV in standby. Kassatka TV allows up to two minutes for startup. On Haier, setting the alarm volume to **Off** disables the scene but leaves the TV’s wake schedule in place.

Automatic playback requires firmware that shares the power-on schedule. Some TVs, including Xiaomi models without a separate timer module, may only support previews and system timers. The idle screensaver delay does not affect the alarm.

</details>

## Send a diagnostic log

1. Press **↓** on the home screen and open **Settings → System → Diagnostic log**.
2. Review the entries and select **Send log**. The confirmation screen highlights **Cancel** by default. Press **→** to select **Send**, then press **OK**.
3. Wait for “Mail server accepted log № …” and save the report ID.
4. Email <log_tv@kassatka.online> with a description of what happened and when. Include the report ID if you have it. **Do not post the log on GitHub.**

- **Empty log?** Repeat the action that caused the error and reopen the log.
- **Upload failed?** Check your internet connection. If **Retry** is available, select it and confirm again. If your TV has an email app, you can also use **Share…**.

## Privacy and permissions

**Technical statistics are enabled by default.** Turn them off under **Settings → System → Usage statistics**. Automatic update checks have a separate setting. Sending a diagnostic log always requires your confirmation. [Read about data use](PRIVACY.md#english).

<details>
<summary><strong>For developers</strong></summary>

[Build guide](BUILD.md) · [Release checksums](https://github.com/dimidron013/Kassatka-TV/releases/download/v3.148/SHA256SUMS.txt) · [Third-party notices and artwork](NOTICE.md)

The source code is available under the [GNU GPL v3](LICENSE).

</details>
