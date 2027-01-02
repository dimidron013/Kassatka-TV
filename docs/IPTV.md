# IPTV in Kassatka TV 4.36

[Русский](IPTV.ru.md) · [Project home](../README.md) · [Remote controls](#live-tv-menu) · [Manage favorites](#manage-favorites) · [Troubleshooting](#troubleshooting-playback)

[**▶ Set up IPTV on your TV**](https://github.com/dimidron013/Kassatka-TV/releases/download/v4.28/Kassatka-TV-IPTV-4.28.mp4) · Kassatka TV 4.28 · recorded on Haier · 1:30 · MP4, 1080p · Russian captions

0:03 IPTV settings · 0:23 Star a channel · 0:28 Check favorites · 0:41 Live TV menu · 0:56 Working channels only

*The video shows 4.28. In 4.36, select Settings IPTV in the control center. In the catalog, look for Filters → Availability.*

## Two ways to open IPTV

**On a phone**, swipe down on the wallpaper and tap **IPTV** below **All apps** to open settings. To watch, tap **IPTV** at the top left of Home. If your favorites are empty, this shortcut opens settings. The instructions below cover the TV remote.

**To watch**, highlight **IPTV** at the top left of Home. The shortcut appears when you have favorites. If you see the last channel card, press <kbd>OK</kbd> to watch with sound or <kbd>↓</kbd> to open favorites. Highlighting the shortcut alone does not start playback. Without a card, <kbd>OK</kbd> opens the list with muted previews.

**To set up IPTV**, select the switches by the clock, then **Settings IPTV**. You can also use **Settings → Home screen → IPTV**. If the shortcut is missing from Home, open **Favorite channels** here, highlight a channel and press <kbd>OK</kbd> to give it a star. If the catalog is empty, [load a playlist first](#first-launch).

## Live TV menu

Open the favorites side panel. Move to the **first channel in the list**, then press <kbd>↑</kbd> once more to highlight **⋯ Menu** beside the heading. Press <kbd>OK</kbd> or <kbd>→</kbd>. Further down the list, hold <kbd>OK</kbd> on any channel to skip the trip to the top.

| Where you are | Remote | Result |
| --- | --- | --- |
| A channel in the side panel | <kbd>↑</kbd> or <kbd>↓</kbd> | Select a channel. Up from the first channel highlights **⋯ Menu** |
| **⋯ Menu** button | <kbd>↓</kbd> | Return to the channel without restarting the preview |
| **⋯ Menu** button | Release <kbd>↑</kbd> and press it again | Close the panel and focus the control center icon by the clock |
| Live TV menu opened with **⋯ Menu** | <kbd>Back</kbd> | Return to the button. Press <kbd>↓</kbd> to return to the list |
| A channel with a live preview | <kbd>OK</kbd> or <kbd>→</kbd> | Watch full screen with sound. If loading failed, the same action retries the connection |
| A channel in the side panel or full screen | Hold <kbd>OK</kbd> | Open the **Live TV menu** |
| Full screen | <kbd>Back</kbd> | Return to the preview. Press again to close the panel |

Select **By number** for the on-screen keypad or **Recent channels** to return to a channel. You can also disable or clear history there. **TV guide** opens the grid, **Search** finds programs and **Folders** switches channel groups. During full-screen playback, **Audio and subtitles** appears when tracks are available.

If you have favorite channels, you can also open **Control center → Live TV menu**.

## Find working channels

1. Open **Control center → Settings IPTV → Check favorite channels**. This option appears once you have at least one favorite. Wait for the summary. The TV checks only the sources of your starred channels.
2. Go back to Home and choose **IPTV side panel → ⋯ Menu → Working channels only**. The current list will show channels with a recent successful result. Turn off the filter to restore the full list. Your stars stay in place.
3. To filter the catalog, open **Control center → Settings IPTV → Favorite channels → Filters → Availability → Working channels only → Apply**. You can combine this with country, category and other filters.

| Status dot | Meaning |
| --- | --- |
| 🟢 Green | The source responded to a check or playback started |
| 🔴 Red | The last attempt failed |
| ⚪ Gray | No recent result |

**Why is the list empty?** Results last up to 15 minutes. If all checks failed or the results expired, preview a channel or check your favorites again. To refresh the filtered list in the side panel, turn the filter off and on again. The list stays fixed while you browse so the selection never jumps to another channel on its own.

**What does Availability mean?** The default, **Exclude unavailable**, can hide a channel for up to 15 minutes after its preview fails and the list refreshes. **Working channels only** shows recent successes. Other channels may simply be untested.

To retry sooner, select **Filters → Availability → All → Apply**. The launcher remembers your choice. Filtering keeps your stars. The side panel has a separate filter in the live TV menu.

A source check does not decode video. Even with a green dot, use the preview to verify playback on your TV. If three or more channels on one server fail, Kassatka TV may show the number of affected channels and the server name.

## First launch

IPTV is on by default. When you first open Home with an empty catalog and a network connection, Kassatka TV loads DropTV and stars up to ten channels. Kassatka TV matches channel names and groups. Possible matches include КИНОТВ, ОТР and Don 24. The exact selection depends on the playlist. To start with the Russian-language iptv-org list in an empty catalog, select **Sources → Add source → iptv-org · In Russian**. The app also looks for up to ten matches in this case.

Updating the app preserves your existing playlist and favorites. If you still see previously starred ANTENNA channels, you can remove their stars manually in settings without resetting IPTV data.

If the playlist does not load, select **DropTV · IPTVMIR** in IPTV settings. After deleting your IPTV data, you can start the download manually. To switch from your own playlist to DropTV, open **M3U playlist → DropTV · IPTVMIR → Replace**.

[RUVIPIEN](https://gitverse.ru/RUVIPIEN) publishes DropTV in the public [IPTVMIR](https://gitverse.ru/RUVIPIEN/IPTVMIR) project on GitVerse. [View the playlist on the main branch](https://gitverse.ru/RUVIPIEN/IPTVMIR/content/main/IPTV_MEGA_PLAYLIST.m3u). Channel availability can change.

## Multiple sources and phone setup

- To supplement your main playlist, open **M3U playlist → iptv-org · In Russian → Enable iptv-org**. The [iptv-org project](https://github.com/iptv-org/iptv) publishes this [Russian-language playlist](https://iptv-org.github.io/iptv/languages/rus.m3u). Disabling it temporarily hides stars for channels exclusive to that source. Enable it again to see them.
- To keep a second playlist, open **Sources → Add source**. You can add an M3U link, a file from USB, an Xtream Codes account or an individual HLS stream. Manage updates for individual playlists in **Sources**.
- On a trusted network, open **Sources → Add from phone**. Connect your phone to the same network, scan the QR code, choose a public playlist and confirm on the TV. The code is valid for up to five minutes. Enter private links and account details directly on your TV.
- To organize favorites, select **Folders → Create folder**. Use **Folders** in the live TV menu to switch between folders and all favorites.

## Manage favorites

1. Open **Control center → Settings IPTV → Favorite channels**. Each page shows up to five channels. Press <kbd>↑</kbd> or <kbd>↓</kbd> to select a row. A muted preview appears on the right when the stream is available.
2. Press <kbd>←</kbd> or <kbd>→</kbd> to turn a page. The selection stays on the same row. If the last page is shorter, it moves to the closest available channel. Shorter screens fit two or four rows per page. Hold either horizontal arrow to move through pages faster.
3. Press <kbd>OK</kbd> briefly to add or remove a star. To review all your stars, select **★ Favorites** by the search field. Narrow screens show only ★. This clears your search and filters. Press <kbd>OK</kbd> on any channel you want to unstar. Choose **All** to return to the full list.
4. To narrow favorites by country or category, combine **Filters → Favorites only** with other filters. If a channel is missing, clear the search field and choose **Reset filters**. [Compare the two availability filters](#find-working-channels).

Press <kbd>↑</kbd> on the first row to reach search. Move right for **★ Favorites** and **Filters** by country or category. Press <kbd>↓</kbd> on the last row to reach **Guide**. Press the opposite arrow to return to the list. <kbd>Back</kbd> takes you straight to IPTV settings from any page of the list.

## See what’s on

1. In **IPTV** settings, open **XMLTV guide → Kassatka TV · TV guide (beta)**. The confirmation screen highlights **Cancel** first. Press <kbd>↓</kbd> to select **Update**, then press <kbd>OK</kbd>.
2. Go to **Favorite channels → Filters**, enable **Has TV guide** and choose **Apply**. The switch appears once a schedule is loaded. It works with search, country, category and the favorites filter.
3. Hold <kbd>OK</kbd> on a channel with a calendar icon, or select **Guide** below the list. A short press on the channel toggles the star.
4. Leave the guide open. When a new show starts, the current and upcoming rows update automatically. A future show you selected stays highlighted. Press <kbd>Back</kbd> to return to the channel.

**What the calendar means.** The channel has at least one listing now or within the next eight days. Schedules may have gaps. You can still open the guide if the stream fails to play.

**Built-in guide.** Kassatka TV downloads a [compressed XMLTV schedule](https://storage.yandexcloud.net/kassatka-tv-iptv/Kassatka-TV/iptv/guide-ru-v1.xml.gz). App updates preserve your playlists, favorites, channel matches and time shift. If the server is unreachable or the file is damaged, the TV keeps the last verified schedule. Live channels work without a guide.

[Share feedback about the guide](https://github.com/dimidron013/Kassatka-TV/issues/new?template=iptv-guide.md). Include your time zone, local time and channel. Keep personal details, logs and playlist URLs private.

**Refresh the schedule.** Return to **XMLTV guide** to check **Last update**. For an online guide, choose **Update** to refresh it now. To update a USB guide, import the new file.

**XMLTV sources in playlist.** A link in the list does not guarantee that the server is available. Under **XMLTV guide**, select a source and press <kbd>OK</kbd>. The launcher checks the beginning of the file. If the format looks valid, choose **Connect** to import it. Only a successful import can replace the existing guide.

If the request times out, try again later or choose another source. The launcher can also identify DNS, HTTP and file format errors. Some channels may have no matching listings even after a successful download. Check the counts at the top and the **Last update** row.

**Large XMLTV files.** You can select iptvx.one if your playlist includes it. Kassatka TV skips a simple `DOCTYPE tv` declaration, including a reference to `xmltv.dtd`. It never fetches the external DTD and rejects internal entity declarations. The import limits are 32 MiB for gzip, 192 MiB for uncompressed XML and 400,000 programmes.

**Is the import still running?** Watch for five steps. The launcher checks the source, downloads XMLTV, reads programs, matches channels and saves the guide. You can cancel before saving starts. A large file may take several minutes on older TVs.

**If the guide has substantially fewer listings**, compare coverage, including favorites. **Keep** is selected by default. **Replace** downloads the file again and applies the new guide. Your stars stay in place.

**If the guide fails to load.** For a format error, check that the link points to XMLTV or a gzip archive of it. For HTTP 404, ask the provider for the current address. A channel can have listings even when its video stream is unavailable.

**Your own guide.** Under **XMLTV guide**, choose **Add from URL** or **Choose file · USB**. Import the schedule separately from the playlist. A successful import replaces the current schedule. Updating the app leaves your own URLs and files unchanged.

In **Live TV menu → TV guide**, choose a future program to set a reminder for five minutes before the start or at the start. Use **Reminders** above the grid to review and remove reminders. If your provider makes a past program available in its archive, choose **Watch from start**. An XMLTV schedule alone cannot provide access to recordings.

**If no programs appear.** The guide covers a selection of channels. Check your TV’s date and time zone. Once a guide is loaded, hold <kbd>OK</kbd> on a playlist channel in **Favorite channels** and choose **Match channel** at the bottom of the schedule. If all shows are off by the same amount, open **XMLTV guide → Time shift, min**.

Holding <kbd>OK</kbd> on an individually added M3U8 stream opens a removal confirmation.

![Kassatka TV 4.23 program grid with a selected show and the Reminders button](../media/guide-4.23.png)

*The screenshot uses sample guide data. Your channel lineup and schedule depend on your source.*

## Add a single M3U8 channel

1. Open **M3U playlist → Add from URL**, enter a direct HLS stream link and select **Download and add**.
2. On the **M3U8 channel** screen, choose a name or keep “My channel”. Select **Add to favorites**. Press <kbd>Back</kbd> to leave without saving.
3. Kassatka TV opens your favorites with the new channel selected. Check the preview. To watch with sound, return to Home and choose **IPTV** at the top left.

The channel stays on your TV when you refresh or replace the playlist. Adding the same link again restores its star without making a duplicate. To delete a channel you added, hold <kbd>OK</kbd> on it under **Favorite channels** and confirm. A short press only changes the star.

## Import your own playlist and program guide

An `.m3u8` link can point to a channel list or a single live stream. Kassatka TV checks the contents. **Importing a full list through “M3U playlist” replaces the primary playlist. To keep both lists, use “Sources”.** When changing sources, stars from the old playlist carry over for channels with a unique matching stream address. If the download or import fails, your saved list stays in place.

- **From a link.** Go to **M3U playlist → Add from URL**, enter a direct playlist link and select **Download and add**.
- **From USB or TV storage.** Open **M3U playlist → Choose file · USB** and select a UTF-8 `.m3u` or `.m3u8` file. If the file contains segments of a single live stream, enter the direct stream link so the TV can retrieve new segments.
- **Program guide.** Open **XMLTV guide** and add a link or select the `.xml`, `.xmltv`, `.xml.gz` or `.xmltv.gz` file for your playlist.

<details>
<summary>Example playlist and link requirements</summary>

Replace the example address with the direct stream link from your provider.

```m3u
#EXTM3U
#EXTINF:-1 tvg-id="one" group-title="News",My channel
https://example.org/live/index.m3u8
```

Use HTTPS for internet sources. When importing a file with older public HTTP links to `.m3u8` streams on the standard port, the app tries HTTPS. The stream remains unavailable if the provider does not support HTTPS. The original file stays unchanged. On your home network, HTTP is also available for private IPv4 addresses. HTTP sends data without encryption.

Web pages, UDP, RTSP and services that require custom headers or a browser login are unsupported.

</details>

## Update or delete a playlist

Select **Update**. The app shows “Updating channel list…” and moves focus to **Favorite channels**. Press <kbd>OK</kbd> to open the saved list. You can preview and star channels while the download runs.

DropTV refreshes daily by default. Turn off **Refresh daily** to update manually. To refresh a file from a USB drive, select the updated file again.

**Delete IPTV data → Delete** removes the playlist, individually added channels, favorites and guide from this TV. Files on your USB drive stay in place.

## Troubleshooting playback

A ring in the preview means the player is loading the channel. If no video data arrives for eight seconds during HLS startup, the player tries an available backup when switching is enabled. If no backup remains, Kassatka TV retries once. While **Reconnecting…** is on screen, you can wait without pressing OK.

**HTTP 403 in a catalog preview.** The source denied access. Hold <kbd>OK</kbd> on the channel to retry, choose another source if available or hide the channel until you reset filters. Hiding keeps its star. Check access with your provider if the error persists.

**Check favorite channels** checks the HLS playlist and reads up to 64 KiB of a video segment. A stream that stops partway through may be marked **Source is unstable**. The check does not decode video. Open the preview to verify playback on your TV.

| Message | What to try |
| --- | --- |
| Source is unstable | Check another channel. If it plays, try a backup or return to the first channel later |
| Access denied · 401, 403 or 451 | Ask your provider about access and regional restrictions |
| URL unavailable · 404 or 410 | Update your playlist or request a new link |
| Request timed out, too many requests · 429, server error · 5xx | Try again later |
| Server not found, connection failed | Check the TV’s network connection |
| TLS error | Check the TV’s date and time |
| Unknown format or unsupported codec | Check the direct stream link or try another stream format |

If the channel has multiple sources, enable **Switch to a backup source**. With DropTV, you can also turn on **Use source ratings**. Recent monitoring data, when available, supplements checks on the TV. A historical score alone cannot turn the status dot green. The preview may show the result of a backup attempt on its own line.

[Report an issue](https://github.com/dimidron013/Kassatka-TV/issues). Include the channel name, TV model, Android and app versions, source type, on-screen message and whether the problem affects the preview or full screen. Keep playlists, stream links, tokens, passwords and personal information out of public reports.
