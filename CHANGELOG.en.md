<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="CHANGELOG.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

# Changelog

**Everything new in Ephyro, latest version first.**

[Download](../../releases/latest) · [README](README.en.md)

</div>

## 0.2.0

- New home screen: large header with title, year, runtime, rating, genres and plot of the selected movie or show
- Own colors: violet and pink like the jellyfish instead of Jellyfin blue, the selected poster gets a colored frame and is the only one showing its title
- Smoother browsing: posters of the next row and the next lines are loaded ahead
- New setting "Transcoding" (Automatic, Never, Always) with a short note on why the server is converting
- Tunneled playback as an option against stutter and audio/video drift
- Light mode for weak sticks: no crossfades, no blurred placeholders and backdrops
- Reload the home screen: press "Home" once more while on the home screen

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-7.svg" alt="7 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | Rows no longer flicker and the focus stays put when an item's progress changes |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | A burst of server messages reloads the home screen once instead of on every message |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Images in memory no longer take room from the playback buffer: the image cache is limited and cleared before every video |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Music queue and media session no longer freeze the interface when skipping or removing tracks |
| <picture><img src="https://img.shields.io/badge/Live_TV-10B981?style=flat-square" alt="Live TV"></picture> | The program guide builds faster, channels are added in batches instead of one by one |
| <picture><img src="https://img.shields.io/badge/Live_TV-10B981?style=flat-square" alt="Live TV"></picture> | Time slots without program data have the right end time again |
| <picture><img src="https://img.shields.io/badge/Security-EF4444?style=flat-square" alt="Security"></picture> | Video addresses no longer end up in the system log together with the access key |

</details>

## 0.1.0

- First own version, based on Jellyfin for Android TV 0.20.2
- Movie and show library scrolls smoothly, backdrops need only a fraction of the memory
- Runs next to the official app without the two signing each other out of the server
- Updates itself: new versions come straight from GitHub and are only installed with a valid signature
- Libraries open without waiting for the server
- "Large" and "Extra large" buffer really hold as many seconds as stated, even at high bitrates
- Own icon and TV banner
