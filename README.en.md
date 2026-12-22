<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="README.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

<img src=".github/icon.png" width="96" alt="">

# Ephyro

**Your Jellyfin library on the TV: smooth, fast and always up to date.**

For Android TV, Google TV and Fire TV from Android 6 · free · no ads, account or tracking

![Version](https://img.shields.io/github/v/release/Hiarni/Ephyro?label=Version&color=5b6cff)
![Android TV](https://img.shields.io/badge/Android_TV-Android_6%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7f52ff?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--2.0-f5a623)

[**Download APK**](../../releases/latest) · [**All versions**](../../releases) · [**Changelog**](CHANGELOG.en.md)

<img src=".github/screenshots/titelbild-en.webp" width="100%" alt="Ephyro">

| Home | Library |
| :---: | :---: |
| <img src=".github/screenshots/startseite.webp" width="420" alt="Home"> | <img src=".github/screenshots/bibliothek.webp" width="420" alt="Library"> |

| Details page | Series |
| :---: | :---: |
| <img src=".github/screenshots/details.webp" width="420" alt="Details page"> | <img src=".github/screenshots/serie.webp" width="420" alt="Series"> |

| Technical details | Settings |
| :---: | :---: |
| <img src=".github/screenshots/technik.webp" width="420" alt="Technical details"> | <img src=".github/screenshots/einstellungen.webp" width="420" alt="Settings"> |

<sub>All titles, covers and people in these pictures are made up.</sub>

</div>

## What Ephyro does differently

| | |
|:--|:--|
| **Smooth library view** | Scroll through movies and shows without stutter, even on weak sticks |
| **Easy on memory** | Backdrops at screen size instead of full 4K resolution |
| **Runs next to the official app** | Own package and device id, the two no longer sign each other out of the server |
| **Updates from within the app** | Checks GitHub every few hours, shows a new version in the top bar and at the top of the settings, installs only versions with a valid signature |
| **A buffer that keeps its promise** | "Large" buffer uses the device's memory instead of stopping after a few seconds of 4K |
| **Libraries in the top bar** | Movies, shows, music and all your own libraries sit at the top next to Home and Favorites, whatever their names |
| **Cinema-style detail page** | Sharp backdrop, title logo, all details in one column, technical details as cards per track; cast in four sizes, cast and chapters can be hidden |
| **Trailers in your app** | Trailers from the internet open in SmartTube, YouTube or another app of your choice |
| **Size as you like it** | The whole interface from 80 to 120 %, covers per library from 50 to 200 % in fine steps (for all libraries at once if you like), round or square, gap between covers, backdrop for each home row and each library on its own |
| **A look of its own, "Deep Sea"** | Night-blue background, round buttons in lavender and violet, large header on the home screen, subtle frame around the selected title |
| **Favorites and filters** | Own tab for all favorites; in the library chips for sorting, unwatched, favorites, genre and A–Z plus a letter rail |
| **Transcoding under control** | Automatic, Never or Always, with a note on why the server is converting |
| **Tunneled playback** | As an option against stutter and audio/video drift |
| **Light mode** | For weak sticks: no crossfades, no blurred placeholders and backdrops |
| **Skipping with the remote** | Left/right skips directly, with a preview image of the target; holding the key gets faster |
| **Sleep timer and night mode** | Pause after 15 to 90 minutes or at the end of the episode; night mode evens out loud and quiet parts |
| **Home screen right away** | Continue watching and new titles appear from the cache before the server answers |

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

## Based on

Ephyro builds on [Jellyfin for Android TV](https://github.com/jellyfin/jellyfin-androidtv) 0.20.2, written by the
Jellyfin contributors. It is an independent continuation, not an official Jellyfin project. Like the original,
Ephyro is licensed under the [GNU GPL 2.0](LICENSE).
