<p align="center">
  <strong>English</strong>&nbsp;·&nbsp;<a href="README.ru.md">Русский</a>　 <a href="#iptv-on-the-home-screen">IPTV</a>　 <a href="#install">Install</a>　 <a href="#remote-controls">Remote</a>　 <a href="#support">Support</a>
</p>

<p align="center">
  <a href="media/home-4.23.png"><picture>
    <source media="(max-width: 600px)" srcset="media/hero-en-mobile.webp">
    <img src="media/hero-en.webp" width="100%" alt="Kassatka TV 4.36 for Android TV and Google TV. Six favorites beneath a starry mountain sky.">
  </picture></a>
</p>

<p align="center">
  <a href="https://github.com/dimidron013/Kassatka-TV/releases/download/v4.36/Kassatka-TV-4.36.apk"><img src="media/get-en.svg" width="177" height="46" alt="Download Kassatka TV 4.36 for Android TV"></a>&nbsp;
  <a href="https://github.com/dimidron013/Kassatka-TV/raw/refs/heads/main/media/kassatka-tv.mp4"><img src="media/tour-en.svg" width="155" height="46" alt="Watch the Kassatka TV 4.28 tour on Haier (1:36)"></a>
</p>

<p align="center">
  <strong><a href="https://github.com/dimidron013/Kassatka-TV/releases/tag/v4.36">Kassatka TV 4.36</a></strong> · Android 8.0 and up · One APK<br>
  Try it without changing your default launcher.<br>
  <sub>Kassatka TV 4.28 on Haier · 1:36 · English and Russian captions · <a href="#iptv-on-the-home-screen">IPTV setup</a></sub>
</p>

## What’s new in 4.36

**One shortcut for app actions.** Hold <kbd>OK</kbd> on a tile on Home or in All apps and choose **Properties** to see how much storage it uses. For larger menus, tips and TV listings, open **Settings → System → Text size**. The tiles keep their size.

**Back to live TV.** Highlight **IPTV** on Home. When the last channel card appears, press <kbd>OK</kbd> to resume with sound or <kbd>↓</kbd> to browse muted previews. The [IPTV guide](docs/IPTV.md) covers the new availability filter, options for HTTP 403 and guide import progress.

**On bright wallpapers**, the clock and tile focus are easier to see. App names and the shortcut hint appear briefly. Tiles have screen reader descriptions. If Android does not confirm your choice of Home app, open **Why did this happen?** in the Home setup guide.

## App sizes and cache

On Home or in **All apps**, hold <kbd>OK</kbd> on a tile and select **Properties**. On a phone, touch and hold the app icon. The card shows the version and a color bar. Phones also show the package name. Blue shows the app itself, mint shows data excluding cache, and yellow shows cache. **Storage used** includes all three. Some TV settings screens list the cache separately from their storage total.

**To see sizes**, select **Open permission settings** if prompted, allow Kassatka TV in Android settings, then press <kbd>Back</kbd>. This permission lets the launcher read storage sizes for other apps. If your firmware hides this screen, use **Storage and cache** to view the figures in Android.

**To clear the cache** on a standard TV, choose **Storage and cache**, then **Clear cache** in Android. Some devices put this command under Storage. Reopen Properties to refresh the figures. **Clear data** resets the app’s settings and may sign you out.

Direct cache clearing on rooted devices is experimental. It requires a separate confirmation and approval from your root manager. If permission is denied or the firmware is incompatible, use **System settings**. Viewing sizes works without root. [About permissions](PRIVACY.md)

For removable user apps, **Uninstall app** opens Android’s confirmation screen. You can still open the app or its notification settings on supported devices.

## Kassatka TV on phones

**Kassatka TV was designed for Android TV and Google TV first.** The same APK includes an experimental phone layout.

In portrait mode, Home shows a large clock, the date and the weather for your selected city. Touch and hold an icon in the catalog to open its app menu.

| Gesture on Home | What happens |
| --- | --- |
| Swipe up on the wallpaper | Open **All apps** and type part of a name. Hidden apps stay hidden. Tap the × in the search bar to see all visible apps again |
| Swipe down on the wallpaper | Open **Control center** for settings, apps, IPTV and wallpaper dimming |
| Swipe left or right across favorites | See more icons when the row is wider than the screen |

<details>
<summary>Preview the phone layout with sample data</summary>

| Clock and weather | App search | Control center |
| --- | --- | --- |
| ![Clock and weather](media/phone-home.webp) | ![App search](media/phone-catalog.webp) | ![Control center](media/phone-center.webp) |

</details>

## IPTV on the home screen

[**▶ Set up IPTV on your TV**](https://github.com/dimidron013/Kassatka-TV/releases/download/v4.28/Kassatka-TV-IPTV-4.28.mp4) · Kassatka TV 4.28 · recorded on Haier · 1:30 · MP4, 1080p · Russian captions

0:03 IPTV settings · 0:23 Star a channel · 0:28 Check favorites · 0:41 Live TV menu · 0:56 Working channels only

*Recorded on 4.28. In 4.36, use Filters → Availability to filter the channel catalog.*

**To watch**, select **IPTV** at the top left of Home. **To change settings** on TV, select the switches by the clock, then **Settings IPTV**. On a phone, swipe down on the wallpaper and tap **IPTV**.

| What you want to do | Where to go |
| --- | --- |
| Watch a channel | On **IPTV**, press <kbd>↓</kbd> if the last channel card is visible, or <kbd>OK</kbd> if it is absent. Browse with the arrows and press <kbd>OK</kbd> for full screen with sound |
| Open the guide, search or folders | Choose **⋯ Menu** above the first channel or hold <kbd>OK</kbd> on any channel in the side panel |
| Return to the channel | If you used the menu button, press <kbd>Back</kbd> and then <kbd>↓</kbd>. The same channel stays selected |
| Add or remove a star | Open **Control center → Settings IPTV → Favorite channels**. Press <kbd>OK</kbd> on a channel. **★ Favorites** shows your starred channels |
| Browse the catalog in settings | <kbd>↑</kbd> and <kbd>↓</kbd> select a row. <kbd>←</kbd> and <kbd>→</kbd> change pages. Each page holds up to five channels |
| Open a channel schedule | In settings, hold <kbd>OK</kbd> on a playlist channel with a calendar icon |

[IPTV setup for 4.36](docs/IPTV.md) · [Remote controls](docs/IPTV.md#live-tv-menu) · [Troubleshooting playback](docs/IPTV.md#troubleshooting-playback)

| Favorite channels | TV guide |
| :---: | :---: |
| [![Stars beside selected channels](media/iptv-4.23.png)](media/iptv-4.23.png) | [![TV guide with a selected program and reminders](media/guide-4.23.png)](media/guide-4.23.png) |

*The screenshots show the Russian interface with sample apps and schedules.*

**First launch.** Once Home is online, Kassatka TV loads DropTV from GitVerse into a new, empty catalog and stars up to ten channels. Updating the app preserves your playlist and favorites. If the shortcut is missing from Home, make sure a playlist is loaded, open **Favorite channels** in IPTV settings and star at least one channel. Highlight a channel to see a muted live preview on the right.

**Add a source.** Open **Settings IPTV → Sources → Add source** to keep your current playlist and add an M3U link, a USB file, an Xtream Codes account or an individual HLS stream. To add a public playlist from your phone on the same trusted network, choose **Add from phone** and confirm on the TV.

**More channels in Russian.** In IPTV settings, choose **M3U playlist → iptv-org · In Russian → Enable iptv-org**. The [iptv-org list](https://github.com/iptv-org/iptv) supplements your existing playlist.

[RUVIPIEN](https://gitverse.ru/RUVIPIEN) publishes DropTV in the public [IPTVMIR](https://gitverse.ru/RUVIPIEN/IPTVMIR) project on GitVerse. [View the playlist on the main branch](https://gitverse.ru/RUVIPIEN/IPTVMIR/content/main/IPTV_MEGA_PLAYLIST.m3u). Playback depends on your region, network, provider and the codecs your TV supports.

## IPTV guide

| Control center | Launcher settings |
| :---: | :---: |
| [![Shortcuts for IPTV, live TV and the sleep timer](media/controls-4.23.png)](media/controls-4.23.png) | [![Home screen, screensaver and remote settings](media/settings-4.23.png)](media/settings-4.23.png) |

1. In the control center, open **Settings IPTV → XMLTV guide → Kassatka TV · TV guide (beta)** and choose **Update**. The guide covers a selection of channels. If a refresh fails, the TV keeps the last verified schedule.
2. To find channels with listings, open **Favorite channels → Filters**, enable **Has TV guide** and choose **Apply**.
3. To browse the grid, open **⋯ Menu → TV guide** in the side panel. Choose a future program to set a reminder.

[Share feedback about the guide](https://github.com/dimidron013/Kassatka-TV/issues/new?template=iptv-guide.md). Include your TV model, Android version, channel and local time. Keep logs and playlist URLs private.

## Put your favorites first

Pin up to six apps to your home screen. Hold <kbd>OK</kbd> to open a tile’s menu and choose **Move**. Press <kbd>↓</kbd> on any favorite to see all apps.

| All apps | Wallpapers |
| :---: | :---: |
| [![Stars mark pinned apps](media/apps-4.23.png)](media/apps-4.23.png) | [![A built-in wallpaper selected for preview](media/wallpapers-4.23.png)](media/wallpapers-4.23.png) |

**Continue watching.** Pick up a movie or series from your home screen. The row shows items from apps that share viewing progress with Android TV.

**Choose your view.** Load a photo from a USB drive, download a moving landscape or let your background change with the weather.

**Control center.** Select the switches by the clock to open settings, change HDMI inputs or set a sleep timer. Choose **Settings IPTV** to add channels. **Live TV menu** is available when you have favorite channels.

**[Wake up in Rivendell](#wake-up-with-rivendell).** On compatible Haier TVs, your TV wakes on schedule and the sound of your chosen scene fades in.

<details>
<summary><strong>Two more screenshots</strong> · Playback and timers</summary>

| Audio and subtitles | Timers on compatible TVs |
| :---: | :---: |
| [![Current audio track and subtitle choices](media/audio-4.23.png)](media/audio-4.23.png) | [![Wake time, alarm volume and sleep timer](media/timers-4.23.png)](media/timers-4.23.png) |

</details>

## Install

**Keep your current home screen while you try it.** Open Kassatka TV like any other app.

1. [Open the latest release](https://github.com/dimidron013/Kassatka-TV/releases/latest) and download the **.apk** file to your TV or USB drive. Open it on your TV. If Android asks for permission, allow your file manager to install the app.
2. Install and open **Kassatka TV**. Choose a language. You can skip weather setup.
3. To make Kassatka TV your default home screen, follow the setup guide. You can skip this step.

To **update to 4.36**, open **Settings → System → Updates → Check now**. Kassatka TV checks the update server and GitHub and offers the newest version it can find. Confirm the download and installation.

If the updater on Android 8.0 or 8.1 cannot find the update, install the [4.36 APK](https://github.com/dimidron013/Kassatka-TV/releases/download/v4.36/Kassatka-TV-4.36.apk) over your current version without uninstalling Kassatka TV.

### Compatibility

- **Android TV and Google TV** running Android 8.0 or later. One APK covers ARM32, ARM64, x86 and x86_64. Connect via Wi-Fi or Ethernet.
- Your TV’s firmware determines whether you can change the default launcher, remap remote buttons or switch HDMI inputs. This APK does not run on Samsung Tizen or LG webOS.
- **Phones.** The layout activates automatically on compact touchscreens with Android’s telephony feature (smallest width below 600 dp). No SIM is needed. Tablets and some firmware versions may show the TV layout.

## Remote controls

| Action | Remote |
| --- | --- |
| Launch an app | Press <kbd>OK</kbd> |
| Pin, move or hide an app | Hold <kbd>OK</kbd> |
| Open All apps | Press <kbd>↓</kbd> on any favorite |
| Return to the same favorite | Press <kbd>Back</kbd> in All apps |
| Open the control center | Press <kbd>↑</kbd> until you reach the switches next to the clock, then press <kbd>OK</kbd> |
| Open settings | Select the first tile in All apps or the first row in the control center |
| Open the live TV menu | In the side panel, press <kbd>↑</kbd> from the first channel, then <kbd>OK</kbd>. You can also hold <kbd>OK</kbd> on any channel |
| Open IPTV settings | Select **Settings IPTV** in the control center |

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

## Support

[Report an issue](https://github.com/dimidron013/Kassatka-TV/issues) with your TV model, Android version and the steps to reproduce it. Help us test IPTV on different TVs. Include the app version, source type (DropTV, iptv-org, your own playlist or a single M3U8 stream), country, error text and whether the problem affects the preview or full screen. Keep playlist and stream URLs, tokens, passwords and personal details out of reports and screenshots.

<details>
<summary><strong>Send a diagnostic log</strong></summary>

1. Press **↓** on the home screen and open **Settings → System → Diagnostic log**.
2. Review the entries and select **Send log**. The confirmation screen highlights **Cancel** by default. Press **→** to select **Send**, then press **OK**.
3. Wait for “Mail server accepted log № …” and save the report ID.
4. Email <log_tv@kassatka.online> with a description of what happened and when. Include the report ID if you have it. **Do not post the log on GitHub.**

- **Empty log?** Repeat the action that caused the error and reopen the log.
- **Upload failed?** Check your internet connection. If **Retry** is available, select it and confirm again. If your TV has an email app, you can also use **Share…**.

</details>

## Privacy and permissions

**Technical statistics are enabled by default.** Turn them off under **Settings → System → Usage statistics**. Automatic update checks have a separate setting. Sending a diagnostic log always requires your confirmation. [Read about data use](PRIVACY.md#english).

<details>
<summary><strong>For developers</strong></summary>

[Build guide](BUILD.md) · [Release checksums](https://github.com/dimidron013/Kassatka-TV/releases/download/v4.36/SHA256SUMS.txt) · [Third-party notices and artwork](NOTICE.md)

The source code is available under the [GNU GPL v3](LICENSE).

</details>

---

<p align="center">⭐ If Kassatka TV has a place on your home screen, give the project a star on GitHub.</p>
