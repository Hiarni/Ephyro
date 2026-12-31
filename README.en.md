<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="README.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

<img src=".github/screenshots/banner-en.webp" width="100%" alt="Ephyro">

# Ephyro

**Your Jellyfin library on the TV: smooth, fast and always up to date.**

For Android TV, Google TV and Fire TV from Android 6 · free · no ads, account or tracking

![Version](https://img.shields.io/github/v/release/Hiarni/Ephyro?label=Version&color=5b6cff)
![Android TV](https://img.shields.io/badge/Android_TV-Android_6%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7f52ff?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--2.0-f5a623)

[**Download APK**](../../releases/latest) · [**All versions**](../../releases) · [**Changelog**](CHANGELOG.en.md)

</div>

## Highlights

### Smooth, and measured

<img src=".github/screenshots/tempo-en.webp" width="100%" alt="Jellyfin for Android TV 0.20.2, Ephyro 0.1 and Ephyro 1.4 compared. Browsing: movies, dropped frames per second 38.7, 38.5 and 1.3; movies, slowest frame 357, 364 and 42 ms; home screen, dropped frames per second 25.3, 24.2 and 0.0. Waiting: open a movie 402, 472 and 352 ms; start a movie 1.36, 1.46 and 1.18 s; open a library 1.09, 1.20 and 0.93 s; app start until the first frame 1.59, 1.58 and 1.85 s, until the first cover 2.40, 2.31 and 2.23 s.">

<sub>Measured on a Fire TV television with around 700 movies, factory settings, all three versions in turn. Browsing with the key held down, median of six runs; waiting, median of eight.</sub>

- **Libraries finish loading in the background**, after that the letter rail jumps to its target at once
- **Home screen right away:** Continue watching, Next up and new titles come from the cache before the server answers
- **Movies and series open without waiting:** The focused title loads ahead, its page is mostly complete at once after pressing OK
- **Movies start faster:** Ephyro asks for intros while the movie page is still open
- **Libraries filled right away:** The cards of your last visit are there at once and are refreshed in the background
- **Wide awake after every pause:** The Wi-Fi stays awake while Ephyro is on the screen, and every press is answered quickly
- **Easy on memory:** backdrops at screen size instead of full 4K resolution

### Old baggage overboard

<img src=".github/screenshots/altlasten-en.webp" width="100%" alt="Ballast dropped: 13,529 lines of Java, Leanback, 36 XML layouts and the old player are gone.">

Ephyro is written entirely in Kotlin, there is not a line of Java left in its own code. The old TV library Leanback is
gone, every page is rebuilt with Jetpack Compose, and there is one player instead of two.

### Everything the way you like it

<img src=".github/screenshots/farben-en.webp" width="100%" alt="Four color themes: Dark, Classic emerald, Muted purple and Black">

- **Four color themes** for the whole app, including Black for OLED TVs
- **Size from 50 to 120 %** for the interface, plus separate cover sizes for each library and each row
- **“Recently added” made to measure:** 5 to 100 titles, set for each row, with what you already watched if you like
- **Focus frame, badges and clock** in many shapes and colors, badges set separately for each kind of media
- **Pick your own order:** top bar, rows of the home page, buttons and rows of the details page, buttons in the player; even the page Ephyro starts with
- **Settings that keep you oriented:** sorted by area, and the edge always shows where you are and how much is left
- **Take your settings along:** back them up with your user on the server and load them on the next device

<img src=".github/screenshots/anpassen-en.webp" width="100%" alt="Setting up focus frame, badges, clock and subtitles, the preview is always at the top">

Focus frame, badges, clock and subtitles show a live preview while you set them up.

### See what really happens

<img src=".github/screenshots/technik-en.webp" width="100%" alt="Technical details: playback direct or converted, video, audio and subtitles as cards">

Even before you start, the technical details show whether a movie plays directly or the server converts it, and why.

## What else is inside

| | |
|:--|:--|
| **One player, three styles** | Info pause, cinema bar or bar with side drawer; pausing shows the description, formats and chapters or the next episodes, or just the picture if you like; afterwards it can go on a few seconds earlier |
| **Skipping with the remote** | Left/right skips directly, with a preview image of the target if the server has them; holding the key gets faster |
| **Subtitles under control** | Search online if the server has a provider, shift in time in steps of 0.1 seconds, and they move up while the controls are open |
| **Picture and sound in step** | Shift the sound in time, and the playback information tells live whether the device, the network or the server is the bottleneck |
| **Wakes your server** | If the computer with your library is asleep, Ephyro can wake it at the start with Wake-on-LAN; home network only, turn it on under **Settings › Accounts and servers** |
| **Audio and subtitles up front** | Choose them on the film page already, and play a single film with another player if you like |
| **Resume, even after a power cut** | The position is saved on the server all along; what you do not want to finish leaves the row from its menu |
| **Mark as watched, or not** | Can be turned off separately for films and episodes |
| **A menu on every card** | Hold OK: play, shuffle, queue, mark as watched, add to the watchlist or to a playlist |
| **Intro, recap and credits** | Separately for each kind: ask, skip on its own or let it run; then the next episode follows, and you set the waiting time |
| **Fallen asleep?** | If you like, Ephyro asks after several episodes or hours whether someone is still watching |
| **Subtitles made to measure** | Size, colors, outline and distance from the edge, with a preview |
| **Sleep timer and night mode** | Pause after 15 to 90 minutes or at the end of the episode; night mode evens out loud and quiet parts |
| **Spoiler protection** | If you like, picture and description of unwatched episodes stay hidden |
| **Series without detours** | Seasons as tabs with the episodes right below, one button goes on with the next unwatched one; if you like, intro and recap are only skipped from the second episode in a row |
| **Watchlist and “Surprise me”** | Mark films and series for later, the same on every device; “Surprise me” suggests an unwatched film, and after a film the next part of its series shows up |
| **PIN per user** | If you like, asked when the app opens and when switching, only on this device; protects accounts that have a password |
| **Shuffle and playlists** | Shuffle everything or only the unwatched; create, fill and sort playlists on the TV, they go on at the first unwatched title |
| **TV guide** | Loads programs in batches and stays smooth even with more than a hundred channels; time zone of your choice |
| **Favorites and filters** | A heart and a bookmark at the top lead straight to favorites and watchlist; favorites can also be a row on the home page; in the library chips for sorting (reversible), unwatched, favorites, genre and A–Z, plus decade, 4K and studio |
| **Search that remembers** | Type or speak; the last eight searches are ready while the search field is empty; the history can be cleared |
| **Music with lyrics** | Lyrics scroll along if the server has them, plus queue and instant mix; the music keeps playing while you browse |
| **Record live TV** | Single programs or whole series right from the TV guide, if your server and your account allow it |
| **Photos** | View albums or play them as a slideshow |
| **Sign in with hardly any typing** | Ephyro finds servers in your home network and signs you in with Quick Connect; several servers and accounts side by side |
| **On the home screen** | Its own channels and “Continue watching” on Android TV 8 or later, matches from your library in the search of the device |
| **A picture that fits your TV** | Match the refresh rate to the movie, override HDR formats one by one, change zoom and speed while watching |
| **Transcoding under control** | Automatic, Never or Always |
| **Large buffer** | Uses the device's memory instead of stopping after a few seconds of 4K |
| **Trailers in your app** | Trailers from the internet open in SmartTube, YouTube or another app of your choice |
| **Screensaver with burn-in protection** | Pictures, title and clock move slowly |
| **For weak sticks** | Light mode leaves out crossfades and blur, tunneled playback is available as an option |
| **Runs next to the official app** | Own package and device id, the two no longer sign each other out of the server |
| **Updates from within the app** | Checks GitHub every few hours and installs only versions with a valid signature |

## A look at the app

<div align="center">

| Home | Library |
| :---: | :---: |
| <img src=".github/screenshots/startseite-en.webp" width="420" alt="Home"> | <img src=".github/screenshots/bibliothek-en.webp" width="420" alt="Library"> |

| Details page | Series |
| :---: | :---: |
| <img src=".github/screenshots/details-en.webp" width="420" alt="Details page"> | <img src=".github/screenshots/serie-en.webp" width="420" alt="Series"> |

| Filter | Playlist |
| :---: | :---: |
| <img src=".github/screenshots/filter-en.webp" width="420" alt="Filter by decade, 4K and studio"> | <img src=".github/screenshots/liste-en.webp" width="420" alt="Playlist with the menu of a title"> |

| Paused player | TV guide |
| :---: | :---: |
| <img src=".github/screenshots/player-en.webp" width="420" alt="Paused player"> | <img src=".github/screenshots/livetv-en.webp" width="420" alt="TV guide"> |

| Favorites | Search |
| :---: | :---: |
| <img src=".github/screenshots/favoriten-en.webp" width="420" alt="Favorites by movies and series"> | <img src=".github/screenshots/suche-en.webp" width="420" alt="Search with results in movies, albums and collections"> |

| Next episode | Next movie in the series |
| :---: | :---: |
| <img src=".github/screenshots/folge-en.webp" width="420" alt="Next up: the next episode is about to start"> | <img src=".github/screenshots/teil-en.webp" width="420" alt="The next part of the movie series with Play, Watch later and Done"> |

| Are you still watching? | Sign in with Quick Connect |
| :---: | :---: |
| <img src=".github/screenshots/schlaf-en.webp" width="420" alt="Question after several episodes in a row: Exit or Continue watching"> | <img src=".github/screenshots/anmelden-en.webp" width="420" alt="Signing in with a code instead of a password"> |

| Music | Screensaver |
| :---: | :---: |
| <img src=".github/screenshots/musik-en.webp" width="420" alt="Music"> | <img src=".github/screenshots/schoner-en.webp" width="420" alt="Screensaver"> |

<sub>All titles, covers and people in these pictures are made up.</sub>

</div>

## Install

1. On the TV, install an app that loads files, e.g. **Downloader** (Fire TV and Google TV).
2. Open `https://github.com/Hiarni/Ephyro/releases/latest/download/Ephyro.apk` there and install it.
3. Start Ephyro, enter your server address and sign in.

Ephyro runs next to the official Jellyfin app, both can be installed at the same time. From 0.3.0 on, Ephyro runs only on devices with an ARM processor, which covers every Fire TV stick, Google TV device and Android TV box of recent years.

## Updates

Ephyro checks for a new version on its own every few hours. When there is one, an “Update” hint appears in the top bar
next to the settings. Clicking it or **Settings › Check for updates** (at the very top) downloads and installs it right
away. Only a package whose signature
matches the built-in key gets installed.

On Android 7 to 11 (Fire OS 6 to 8) Ephyro has itself compiled completely once in the background after every update
and then runs at full speed right away. This takes about a minute.

On Android 12 or later the app opens a little faster, because every version comes with a recorded startup profile.

## Based on

Ephyro builds on [Jellyfin for Android TV](https://github.com/jellyfin/jellyfin-androidtv) 0.20.2, written by the
Jellyfin contributors. It is an independent continuation, not an official Jellyfin project. Like the original,
Ephyro is licensed under the [GNU GPL 2.0](LICENSE).
