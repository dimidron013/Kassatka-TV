# Privacy and permissions · Данные и разрешения

## Русский

**Статистика включена по умолчанию.** На видимом главном экране при наличии сети лаунчер отправляет технический отчёт на `logs.kassatka.online/v1/tv-stats`. Первая отправка возможна через минуту после первого открытия главной. Далее выполняется одна попытка в сутки и дополнительная после обновления. При совпадении условий отправляется один отчёт.

В отчёте есть случайные идентификаторы установки и отчёта, номер отправки, версия приложения и Android, производитель и модель, объём памяти процесса при доступности, состояние службы пульта и нескольких функций, счётчики кадров, сбоев и обновлений. С версии 3.128 в отчёт также входят суммарные числа проверенных APK, установок и ошибок по источнику (S3 или GitHub) и переходов на резервный источник. История просмотра, город, имена приложений, журнал, серийный номер, MAC-адрес, имя сети и пароли в этот отчёт не входят.

Отключение в «Настройки → Система → Статистика использования» удаляет локальный идентификатор и счётчики. При повторном включении создаётся другой ID. Уже отправленные отчёты остаются до истечения срока хранения. По политике сервиса показания хранятся 90 дней, состояние установки удаляется через 90 дней без активности, суточные агрегаты без идентификаторов хранятся 365 дней, резервные копии — 7 дней.

**Журнал отправляется отдельно.** Перед подтверждением посмотрите отчёт на экране. Он может содержать модель, версию, коды клавиш, ошибки, замеры производительности и состояние главного экрана и службы кнопок при запуске, засыпании и пробуждении. При подтверждении отчёт уходит через `logs.kassatka.online/v1/tv-logs` в поддержку. Контакт — log_tv@kassatka.online.

При расследовании вылета журнал может включать время и обстоятельства завершения процесса, последний экран, сведения о памяти, тип исключения и отфильтрованные строки стека. На Android 11 и новее приложение также запрашивает у Android доступные причины завершения собственных процессов. Эти подробности можно проверить до отправки журнала.

### IPTV

На главном экране при наличии сети новый пустой каталог по умолчанию загружает плейлист DropTV с GitVerse. При выборе собственного источника телевизор запрашивает плейлист M3U и программу XMLTV по указанным адресам. Настройка **Обновлять раз в сутки** управляет повторными запросами к источникам по ссылке.

Если подключить iptv-org, телевизор загружает русскоязычный список с `iptv-org.github.io`. Программа Кассатки (бета) загружается с `storage.yandexcloud.net` при выборе этого источника. Для подключения Xtream Codes телевизор передаёт данные учётной записи указанному поставщику. Логотипы каналов и архивные передачи могут загружаться с адресов, предоставленных источником.

**Добавить с телефона** открывает на телевизоре временную страницу в локальной сети. Телефон передаёт выбор открытого плейлиста по HTTP без шифрования. Сеанс действует до пяти минут, добавление подтверждается на ТВ. Используйте доверенную сеть, не публикуйте QR-код и вводите личные ссылки только на телевизоре.

Выделение канала в избранном может открыть сетевой поток ещё до нажатия **OK**. Превью без звука, просмотр, проверка доступности и переход на резервный источник обращаются к серверам поставщиков. Эти серверы видят IP подключения и запрошенный адрес, который может содержать данные доступа. Предпочитайте HTTPS. Локальный HTTP передаёт запрос без шифрования.

Для DropTV с резервными источниками Кассатка может загрузить общие файлы рейтингов и недавних проверок доступности с `download.kassatka.online`. Телевизор сопоставляет адреса локально. Сервис рейтингов не получает от приложения выбранные каналы, адреса потоков и их хеши. Эту функцию можно отключить в разделе IPTV.

Плейлист, адреса источников, избранные каналы и программа хранятся на телевизоре. Выберите **Настройки → Главный экран → IPTV → Удалить данные IPTV** и подтвердите удаление. Исходные файлы на флешке и у поставщика сохранятся. Не публикуйте личные ссылки, токены и снимки с данными доступа.

Папки, напоминания и список недавно просмотренных каналов хранятся на телевизоре. В **Меню эфира → Недавние** можно отключить сохранение истории и очистить её.

### Остальные функции

- Служба специальных возможностей для пульта включается в Android вручную. Она получает события смены окон и клавиш для назначений, вызова панелей и контроля простоя. Настройка службы не запрашивает чтение содержимого окон.
- Лаунчер читает список доступных приложений для каталога. Доступ Android к телепрограммам нужен для поддерживаемых полок просмотра. Карточки могут загружать обложки по ссылкам поставщиков.
- Для показа размеров в «Свойствах» можно разрешить в Android доступ к истории использования. Карточка запрашивает у Android объёмы приложения, данных и кэша выбранного пакета. Она не читает историю запусков и не отправляет эти размеры на сервер. Доступ можно отозвать в специальных разрешениях Android.
- На обычных устройствах очистку выполняет Android. На устройствах с root дополнительная команда очистки запрашивает права суперпользователя только после подтверждения. Эти права дают широкий доступ к устройству. Запрос относится к кэшу выбранного приложения основного профиля. Удаление приложения требует отдельного системного подтверждения.
- При определении города по сети запрос уходит в Sypex Geo. Поиск города передаёт запрос в Open-Meteo, получение погоды использует координаты. При сетевых запросах получатель видит IP подключения.
- Для обоев и заставок могут использоваться файлы устройства, Unsplash и `download.kassatka.online`. Выбор своих файлов может потребовать доступа к фото и видео. Тот же домен обслуживает обновления. С версии 3.133 при ручной или автоматической проверке лаунчер запрашивает описание релиза у основного сервера и GitHub Releases. Загрузка APK начинается по выбору пользователя. Оба источника и серверы загрузки GitHub видят IP-адрес при подключении. Автопроверка отключается отдельно.
- При настройке Emby и TorrServer приложение связывается с указанными серверами. Для Emby используйте HTTPS. На локальном HTTP логин, пароль и данные сеанса передаются без шифрования.
- Разрешение на установку приложений используется для обновления через системный установщик. Сохраните экспорт настроек в доверенном месте.

## English

**Technical reporting is on by default.** With Home visible and a network connection available, the app contacts `logs.kassatka.online/v1/tv-stats` at most once per day plus an attempt after a version change. The first attempt is delayed by at least one minute after first opening Home. Simultaneous triggers produce one report.

The report contains random installation and report IDs, a sequence number, OS and app versions, device make and model, process memory if available, remote service state, feature flags, and aggregate frame, crash and update counters. It excludes viewing history, city, app names, diagnostic logs, serial numbers, MAC addresses, Wi-Fi names and passwords.

Since 3.128, technical reports also include cumulative counts of verified downloads, installations and errors by source (S3 or GitHub), and fallback counts.

Disable reporting in Settings → System → Usage statistics to erase the local ID and counters. Enabling it again creates a fresh ID. Previously submitted data expires under the service policy. Reports are kept for 90 days, installation state expires after 90 inactive days, daily aggregates without identifiers are kept for 365 days and backups for seven days.

**Diagnostics require separate confirmation.** Review the report first. It may include device model, version, remote key codes, errors, performance samples, and the state of Home and the remote service at startup, sleep and wake. Confirmation sends it via `logs.kassatka.online/v1/tv-logs` to support at log_tv@kassatka.online.

To help explain a crash, the diagnostic log can include the time and circumstances of a process exit, the last screen, memory information, the exception type and filtered stack frames. On Android 11 and later, the app also asks Android for available exit reasons for its own processes. You can review these details before sending the log.

- Android accessibility for remote controls is optional. The service receives window changes and key events for shortcuts, panels and idle detection. It does not request window contents.
- The catalog uses installed apps. TV listings access enables supported viewing shelves. Artwork may come from provider URLs.
- Android usage access is optional. Properties requests the storage sizes for the selected package, including app data and cache. It does not read app launch history or send these sizes to a server. You can revoke usage access in Android special app access settings.
- Android handles cache clearing on standard devices. On rooted devices the optional direct action requests superuser access only after confirmation. Superuser privileges give broad access to the device. The request targets the selected app’s cache in the owner profile. Uninstalling an app requires separate confirmation in Android.
- Network city detection contacts Sypex Geo. Open-Meteo processes city searches and coordinates for weather. Network services can see the connecting IP address.
- Wallpapers and screensavers can use local files, Unsplash and `download.kassatka.online`. Personal files may require photo or video access. The download host also serves app updates. From 3.133, manual and automatic checks request release metadata from both the download host and GitHub Releases. Downloads require user action. Both sources and GitHub asset servers receive the connecting IP address when contacted. Automatic checks have a separate switch.
- Optional Emby and TorrServer integrations connect to the servers you configure. Prefer HTTPS. Local HTTP transmits credentials and session data in clear text.
- The Android package installer handles confirmed updates. Keep exported settings in a trusted location.

### IPTV

When Home is online, an empty new catalog downloads the DropTV playlist from GitVerse by default. If you enter custom M3U or XMLTV URLs, the TV contacts those providers. **Refresh daily** controls recurring requests for linked sources.

When enabled, iptv-org retrieves a Russian-language playlist from `iptv-org.github.io`. Selecting Kassatka TV’s guide (beta) requests schedule data from `storage.yandexcloud.net`. For Xtream Codes, the TV submits account details to your chosen provider. Channel logos and archive playback can contact addresses supplied by the source.

**Add from phone** opens a temporary page on your TV’s local network. Your phone sends a public playlist selection over unencrypted HTTP. The session lasts up to five minutes and you confirm the request on the TV. Use a trusted network, keep the QR code private and enter private links directly on the TV.

Highlighting a channel in Favorite channels can start a network stream before you press **OK**. Muted previews, playback, availability checks and fallback streams contact provider servers. These servers see your IP address and the requested URL, which may contain access credentials. Prefer HTTPS. Local HTTP sends requests in clear text.

For DropTV with backup sources, Kassatka TV can download shared ratings and recent availability data from `download.kassatka.online`. The TV matches addresses locally. The app does not send channel selections, stream URLs or their hashes to the ratings service. You can turn ratings off in IPTV settings.

The TV stores the playlist, source URLs, favorite channels and guide. To remove them from this TV, choose **Settings → Home screen → IPTV → Delete IPTV data** and confirm. Original files on USB drives or provider servers remain in place. Keep private links, tokens and screenshots containing access details out of public reports.

Folders, reminders and recent channels are stored on your TV. To disable or clear viewing history, open **Live TV menu → Recent channels**.
