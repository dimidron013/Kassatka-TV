# Project and third-party notices

The original Android launcher source code in this project is distributed under the GNU General Public License, version 3. See [LICENSE](LICENSE).

[ZXing Core 3.5.3](https://github.com/zxing/zxing) generates QR codes for local IPTV setup. See the [ZXing notice](app/src/main/assets/licenses/ZXing-NOTICE.txt) and [Apache License 2.0](third-party/httpcore/LICENSE). The interface uses [Manrope](https://github.com/googlefonts/manrope) under the [SIL Open Font License 1.1](app/src/main/assets/Manrope-OFL.txt).

The app uses Apache HttpComponents HttpCore 4.4.16. See the [Apache License 2.0](third-party/httpcore/LICENSE) and [upstream notice](third-party/httpcore/NOTICE). IPTV playback uses [AndroidX Media3](https://github.com/androidx/media) ExoPlayer and its HLS module, version 1.4.1, under the [Apache License 2.0](third-party/httpcore/LICENSE). AndroidX annotation-jvm 1.9.1 is a compile-only dependency. JUnit and Robolectric are test dependencies. JaCoCo measures test coverage.

The project name, app icon, third-party marks, wallpapers, preview images, sounds and media have separate provenance. The source-code license does not grant trademark rights or additional rights to third-party media. Installed app icons and banners come from their Android packages. Remote media and third-party services remain subject to their own terms.

Исходный код Android-лаунчера распространяется по GNU GPL версии 3. Условия для сторонних компонентов приведены выше. Права на товарные знаки и сторонние материалы следует проверять отдельно.

## IPTV sources · Источники IPTV

The optional [iptv-org/iptv](https://github.com/iptv-org/iptv) source uses the project's [Russian-language playlist](https://iptv-org.github.io/iptv/languages/rus.m3u). The TV retrieves it when you enable that source. Channel availability and viewing rights depend on the stream providers.

Дополнительный источник [iptv-org/iptv](https://github.com/iptv-org/iptv) использует [русскоязычный плейлист](https://iptv-org.github.io/iptv/languages/rus.m3u) проекта. Телевизор загружает его при подключении источника. Доступность каналов и условия просмотра зависят от поставщиков трансляций.

[RUVIPIEN](https://gitverse.ru/RUVIPIEN) publishes the DropTV playlist in the public [IPTVMIR](https://gitverse.ru/RUVIPIEN/IPTVMIR) project on GitVerse. [View the playlist on the main branch](https://gitverse.ru/RUVIPIEN/IPTVMIR/content/main/IPTV_MEGA_PLAYLIST.m3u). Kassatka TV retrieves that playlist directly from GitVerse. Third-party providers supply the streams. Use sources you are authorized to access.

Плейлист DropTV публикует [RUVIPIEN](https://gitverse.ru/RUVIPIEN) в открытом проекте [IPTVMIR](https://gitverse.ru/RUVIPIEN/IPTVMIR) на GitVerse. [Плейлист в ветке main](https://gitverse.ru/RUVIPIEN/IPTVMIR/content/main/IPTV_MEGA_PLAYLIST.m3u). Кассатка загружает этот список напрямую с GitVerse. Эфир передают сторонние поставщики. Используйте источники, к которым у вас есть доступ.
