<div align="center">

<img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1e9-1f1ea.svg" width="18" alt="DE"> <a href="CHANGELOG.md">Deutsch</a> &nbsp;·&nbsp; <img src="https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f1ec-1f1e7.svg" width="18" alt="GB"> <b>English</b>

# Changelog

**Everything new in Ephyro, latest version first.**

[Download](../../releases/latest) · [README](README.en.md)

</div>

## 1.5.0

- A movie or series page is there sooner after pressing OK, mostly complete at once: the focused title loads ahead
- Movies start faster: Ephyro asks for intros while the movie page is still open
- Libraries show the cards of your last visit at once and refresh them in the background
- Every press is answered quickly even after a pause: the Wi-Fi stays awake while Ephyro is on the screen
- On Android 12 or later the app opens a little faster

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-26.svg" alt="26 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Detail_page-0EA5E9?style=flat-square" alt="Detail page"></picture> | Resume always starts at the latest position, even after watching further on the phone or pressing OK right after coming back |
| <picture><img src="https://img.shields.io/badge/Detail_page-0EA5E9?style=flat-square" alt="Detail page"></picture> | Open pages show by themselves what was watched or marked on another device |
| <picture><img src="https://img.shields.io/badge/Detail_page-0EA5E9?style=flat-square" alt="Detail page"></picture> | A heart or "watched" pressed while the page reloads stays set |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | If the network was briefly gone at the end of a movie, the position is reported afterwards |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | With an external player the page follows to the episode watched last |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Resume is right even if the server does not know yet where the last film was stopped, for series and external players too |
| <picture><img src="https://img.shields.io/badge/Home_screen-8B5CF6?style=flat-square" alt="Home screen"></picture> | After a short connection gap changes from other devices are caught up on |
| <picture><img src="https://img.shields.io/badge/Home_screen-8B5CF6?style=flat-square" alt="Home screen"></picture> | Settings that arrive after the sign in change the rows by themselves |
| <picture><img src="https://img.shields.io/badge/Home_screen-8B5CF6?style=flat-square" alt="Home screen"></picture> | Continue watching waits after a film until the server knows the new position |
| <picture><img src="https://img.shields.io/badge/Series-10B981?style=flat-square" alt="Series"></picture> | Season rows and overviews show marks from other devices |
| <picture><img src="https://img.shields.io/badge/Series-10B981?style=flat-square" alt="Series"></picture> | After an episode was watched to its end a slow server never makes the same one start again, with an external player too |
| <picture><img src="https://img.shields.io/badge/Search-06B6D4?style=flat-square" alt="Search"></picture> | Results show the watched mark and progress after watching |
| <picture><img src="https://img.shields.io/badge/Search-06B6D4?style=flat-square" alt="Search"></picture> | Results follow changes on other devices while they are shown |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Watched titles show their mark everywhere, not only among the first 100 |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | After standby titles further down are refreshed too |
| <picture><img src="https://img.shields.io/badge/Sign--in-22C55E?style=flat-square" alt="Sign-in"></picture> | Signing out and removing in the settings count as soon as the app is left and end the access on the server too |
| <picture><img src="https://img.shields.io/badge/Sign--in-22C55E?style=flat-square" alt="Sign-in"></picture> | If the device was removed on the server the sign in appears instead of a connection error |
| <picture><img src="https://img.shields.io/badge/Sign--in-22C55E?style=flat-square" alt="Sign-in"></picture> | An account removed during the sign in does not come back |
| <picture><img src="https://img.shields.io/badge/Sign--in-22C55E?style=flat-square" alt="Sign-in"></picture> | If the server could not be reached when signing out, the access is ended at the next start |
| <picture><img src="https://img.shields.io/badge/Remote_control-6366F1?style=flat-square" alt="Remote control"></picture> | While nobody is signed in the phone starts no playback |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | The channel watched last belongs to each user |
| <picture><img src="https://img.shields.io/badge/Launcher-9333EA?style=flat-square" alt="Launcher"></picture> | Tiles of a removed account disappear at once, two accounts are never mixed |
| <picture><img src="https://img.shields.io/badge/Updates-CA8A04?style=flat-square" alt="Updates"></picture> | If an update found earlier was replaced by a newer one, Ephyro loads the newest right away |
| <picture><img src="https://img.shields.io/badge/Updates-CA8A04?style=flat-square" alt="Updates"></picture> | The question whether to install no longer appears over a running film or another app |
| <picture><img src="https://img.shields.io/badge/Updates-CA8A04?style=flat-square" alt="Updates"></picture> | The update hint stays after a cancelled or failed attempt, missing storage is named as the reason |
| <picture><img src="https://img.shields.io/badge/Updates-CA8A04?style=flat-square" alt="Updates"></picture> | No install question between two episodes, an update that is not available right now is called so |

</details>

## 1.4.0

- Edit playlists: add films, episodes and songs from their menu, create new lists, move and remove titles in the list
- New “Filter” button in the library: narrow down by decade, 4K only and studio
- Remove from “Continue watching”: started titles leave the row from the menu, without counting as watched
- Wake the server: if your server is asleep, Ephyro wakes it at the start and waits until it is ready. Turn it on under Settings › Accounts and servers at the server itself, only in the home network and only if the computer supports Wake-on-LAN
- Shift the sound in time when it does not match the lips: in the player under “Audio track”, with left and right
- The playback information in the player shows live whether the video runs smoothly: dropped frames, buffer, network and decoder, with a clear verdict on what is holding it up
- The last eight searches are at hand while the search field is empty
- The logo is in its final place from the very first moment of the start

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-1.svg" alt="1 bug fix – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Search-06B6D4?style=flat-square" alt="Search"></picture> | The typed text can be seen again in the selected search field |

</details>

## 1.3.1

- Ready sooner: the rows of the home screen appear earlier, and it takes almost half a second less on average until everything has loaded (measured on a Fire TV television)
- Full speed sooner after an update, even if you open Ephyro right away

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-3.svg" alt="3 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Performance-16A34A?style=flat-square" alt="Performance"></picture> | Opening Ephyro right after an update no longer stops the one-time compilation in the background (Android 7 to 11, Fire OS 6 to 8). Until now this kept the app slow for longer |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | The last known rows and the libraries in the top bar are there sooner at the start |
| <picture><img src="https://img.shields.io/badge/TV_home_screen-9333EA?style=flat-square" alt="TV home screen"></picture> | The channels on the Android TV home screen are updated when you leave the app and hourly instead of when you open it, where they slowed Ephyro down |

</details>

## 1.3.0

- PIN per user: if you like, Ephyro asks for a PIN when the app opens and when switching, only on this device. It protects accounts that have a password; if you forget it, the password helps
- Search subtitles online: in the player under subtitles, if your server has a provider and your account may. OK loads them onto the server and turns them on
- Shift subtitles in time, in steps of 0.1 seconds with left and right. While the controls are open they move up
- Choose audio and subtitles before starting: a button on the film page, or under “Other options” when space is short
- Play a single film with another installed player (“Other options”) without changing the setting
- Favorites as a row of their own on the home page (Settings › Home)
- Shuffle only what is unwatched: for series, seasons, collections and lists, “Shuffle all” asks whether to play everything or only the unwatched
- Playlists go on at the first unwatched title and show how many are watched already
- Reverse the sorting: in the library, press OK again on the chosen one
- The button to skip intro, recap and credits is also in the controls while that part runs
- Optionally jump back 2 to 15 seconds after a pause, plus a pause without any overlay (Settings › Player and controls › Player controls)
- Finer speeds: 0.9×, 1.1×, 1.2× and 1.3×

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-22.svg" alt="22 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | Episodes made of two files play completely, also in the queue and when shuffled |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | The chosen version of an episode plays, and the episodes after it are no longer missing |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | The next episode keeps the same audio track and subtitles, not just the same language |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | Seeking and resuming in files without an index no longer jumps to the beginning |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | Dolby Vision is no longer lost when the server repacks a file, and HDR10+ plays without conversion on devices with HDR10 |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | A film made of two files also plays completely from a chosen chapter and from a playlist, and the next part of the film series is suggested afterwards |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | If the server can't deliver the chosen audio or subtitles, the film goes on with the previous ones instead of ending |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | If a film can only start from the beginning, the remembered position is kept |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | A song in a mixed list no longer sends the videos to the music player |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Very long lists sent from the phone start again |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | "Still watching?" counts an episode made of two files only once |
| <picture><img src="https://img.shields.io/badge/Sound-CA8A04?style=flat-square" alt="Sound"></picture> | If a device can't output Dolby or DTS sound (over Bluetooth for example), it comes as AAC after two tries instead of not at all |
| <picture><img src="https://img.shields.io/badge/Sound-CA8A04?style=flat-square" alt="Sound"></picture> | The power saving sound output is only used for music, with videos it caused trouble on some devices |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | The watchlist keeps the place you give it on the home page |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | A row like favourites or watchlist no longer comes back after its place was used and emptied in another app |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Collections also show with Jellyfin server 12 |
| <picture><img src="https://img.shields.io/badge/Playlists-10B981?style=flat-square" alt="Playlists"></picture> | Starting from a playlist respects the rewind set for resuming |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Audio books and albums of the same name no longer end up in an album |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | 576p is no longer called 480p |
| <picture><img src="https://img.shields.io/badge/Pictures-14B8A6?style=flat-square" alt="Pictures"></picture> | Pictures show again on some cheap projectors |
| <picture><img src="https://img.shields.io/badge/TV_home_screen-9333EA?style=flat-square" alt="TV home screen"></picture> | Without the rows on the home screen of the TV, Ephyro no longer wakes the server every hour |
| <picture><img src="https://img.shields.io/badge/Screensaver-7C3AED?style=flat-square" alt="Screensaver"></picture> | The screensaver no longer keeps loading pictures after pressing Home |

</details>

## 1.2.0

- “Recently added” shows as many titles as you like: 5, 10, 20, 30, 50 or 100, for all rows or for each one on its own (Settings › Home)
- What you watched can stay in “Recently added” instead of disappearing; the switch counts for your Jellyfin account, so in other apps too
- Films and episodes can stay unwatched after you watched them, set separately (Settings › Player and controls › After watching)
- Cast pictures on the details page can be round, with the name always below (off by default)
- The bar in the player runs through the colors of the color scheme, from violet to pink by default

## 1.1.0

- Series without detours: seasons are now tabs with the episodes right below, and one button goes on exactly where you left off
- OK in “Continue watching” plays at once; the details and “Play from beginning” are in the menu of the card (can be turned off)
- Watchlist: mark films and series for later, with a page and a home row of its own, the same on every device. A heart and a bookmark at the top lead to favorites and watchlist
- Film series: when a film ends the next part shows up, it only starts with OK (can be turned off)
- “Surprise me” in film libraries suggests a random film you have not seen yet
- Skip intro and recap only from the second episode in a row, if you like
- Settings sorted anew: every entry shows its current value, and the edge always tells where you are and how much is still to come
- Preview images while seeking can have any size, 720p too
- Soft transitions are off by default, which keeps simple devices fluid; turn them on in Settings › Design and size
- Safer sign-in: signing out also counts on the server, and after a change of the server address you sign in once more

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-118.svg" alt="118 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Audiobooks resume where you left off instead of starting over |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Playing from a phone or browser no longer closes the app when an external player is set |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | With cinema intros the external player also starts when a film plays from the beginning |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Pause also works while the video is still loading |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Leaving a page before the server answered no longer opens the player |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Next and previous via media keys or voice no longer restart the current video |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Choosing a quality while the next title loads no longer starts it at the position of the previous one |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Changing the audio track during the start delay no longer leaves the video paused |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Intros and recaps starting at 0:00 are also skipped when episodes follow each other directly |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | The sleep timer set to the end of the item no longer stays on after the last title |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Playing the first unwatched starts the first episode still open, not episode 1 again |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | External player: the position is kept even when the system ended Ephyro in the meantime |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | External player: the film no longer starts again after leaving it |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | The next up screen no longer stays empty when the server does not answer |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | If the TV was turned off during next up, the episode no longer starts on its own afterwards |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | External player: the position always goes to the right user, also with always sign in |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | If the chosen external player was uninstalled, videos start in the built-in player again |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | External player: after the film you are still signed in to Ephyro, even with automatic sign-in off |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Changing the quality in a pause keeps the playback visible on the server |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | After BACK on “Next up” the next episode no longer starts after all |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | External player: a film that was only opened briefly no longer counts as watched, and leaving the player normally no longer shows an error |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | Preview images while seeking (trickplay) can have any size. 720p images crashed the app |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | Leaving the seek bar right after seeking no longer leaves playback silent and frozen |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | With an unknown length the seek bar no longer draws past its edge |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | The sleep timer set to the end of an episode is only shown for that episode |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | The technical details show the chosen audio track instead of always the first |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | Seeking right after next episode no longer moves the new episode to the position of the old one |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | The bar no longer stays over the next episode after a jump to the end |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | The refresh rate of the video before no longer stays when the next one names none |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | In recordings with teletext the subtitles and the audio track are right again |
| <picture><img src="https://img.shields.io/badge/Player-F97316?style=flat-square" alt="Player"></picture> | Videos the device fails on are more likely to play after all: with the last try the server really converts them |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | A song that fails is skipped, and play works again after an error |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | What you add after a list has ended plays right away instead of the old album again |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Removing the song that is playing also works for the last one, and shuffle and previous stay correct |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Previous goes straight to the song before after repeats |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Songs without an artist of their own show the album artist |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | When the server is briefly gone the queue no longer runs through to its end, and play works again afterwards |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Pause from headphones or the system also works while buffering |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Lyrics and progress follow when you seek, also while paused |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | With a song twice in the queue the selection stays on it when the song changes |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | PLAY on a track resumes paused music |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | With a song twice in the list only the line that plays is marked |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | With a song twice in the queue, OK on the second one plays from there |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Music keeps playing reliably behind other apps, the system no longer ends Ephyro meanwhile |
| <picture><img src="https://img.shields.io/badge/Photos-14B8A6?style=flat-square" alt="Photos"></picture> | Large photo folders open faster and need less memory |
| <picture><img src="https://img.shields.io/badge/Photos-14B8A6?style=flat-square" alt="Photos"></picture> | The slideshow no longer runs on while Ephyro is in the background |
| <picture><img src="https://img.shields.io/badge/Remote_control-6366F1?style=flat-square" alt="Remote control"></picture> | Adding to the queue from a phone or browser no longer replaces the music that is playing |
| <picture><img src="https://img.shields.io/badge/Remote_control-6366F1?style=flat-square" alt="Remote control"></picture> | While music plays behind another app Ephyro still reacts to the remote control from your phone |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | The guide is correct on the nights the clocks change |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | Planned recordings can be opened and cancelled even when the guide no longer knows the program |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | After changing the channel the record button always belongs to the running program |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | Previous channel is no longer missing on the first channel after the start |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | After a network dropout the guide loads what is missing by itself |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | Recordings planned in the player and the last watched order are right in the guide at once |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | Previous hours no longer jumps forward in the guide |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | On now no longer shows ended programs in the live TV overview |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | Series recordings on single weekdays no longer show null |
| <picture><img src="https://img.shields.io/badge/Live_TV-EF4444?style=flat-square" alt="Live TV"></picture> | Left open, the guide always shows what is on right now |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | “On now” no longer shows programs that have ended |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | Deleting a series also removes its episodes from continue watching and search |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | After marking a card as watched, next up and continue watching are up to date again |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | Deleted titles disappear everywhere, on the home screen too |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | Recently added is up to date right after watching or marking |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | Continue watching and next up show new hearts at once, home videos update the rows too |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | What was watched or marked on the phone shows on the home screen as soon as you come back |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | The edge of a notice card no longer shows above the selected row |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | The focus stays on the chosen filter after a short server outage |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Random and shuffle all tell when the server does not answer |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | In very large filtered libraries no title is missing anymore after watching one |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | The largest covers always fit the screen, and the letter bar shows long alphabets completely |
| <picture><img src="https://img.shields.io/badge/Covers-A855F7?style=flat-square" alt="Covers"></picture> | A cover missing because of an outage loads again by itself |
| <picture><img src="https://img.shields.io/badge/Covers-A855F7?style=flat-square" alt="Covers"></picture> | Wide series pictures have their blurred preview back while loading |
| <picture><img src="https://img.shields.io/badge/Covers-A855F7?style=flat-square" alt="Covers"></picture> | Menu and the PLAY key also work for music videos and audiobooks |
| <picture><img src="https://img.shields.io/badge/Series-10B981?style=flat-square" alt="Series"></picture> | After several episodes in a row all of them are marked as watched on the season page, not only the last one |
| <picture><img src="https://img.shields.io/badge/Series-10B981?style=flat-square" alt="Series"></picture> | Play next episode only shows when there is a next one |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | The trailer button also works with another version chosen |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | Android 6: technical details no longer close the app |
| <picture><img src="https://img.shields.io/badge/Favorites-E11D48?style=flat-square" alt="Favorites"></picture> | Seasons marked with the heart appear in the favorites |
| <picture><img src="https://img.shields.io/badge/Favorites-E11D48?style=flat-square" alt="Favorites"></picture> | All favorites are shown, no longer just the first 100 per row |
| <picture><img src="https://img.shields.io/badge/Search-06B6D4?style=flat-square" alt="Search"></picture> | The system search also finds titles while Ephyro is not running, and respects the spoiler protection |
| <picture><img src="https://img.shields.io/badge/Search-06B6D4?style=flat-square" alt="Search"></picture> | The selection is no longer lost when new results arrive while you are in the old ones |
| <picture><img src="https://img.shields.io/badge/Search-06B6D4?style=flat-square" alt="Search"></picture> | Voice search is there on Android 11 and later too |
| <picture><img src="https://img.shields.io/badge/Backdrop-475569?style=flat-square" alt="Backdrop"></picture> | Backdrops disappear right after you turn them off |
| <picture><img src="https://img.shields.io/badge/Clock-CA8A04?style=flat-square" alt="Clock"></picture> | Show clock now works everywhere, also in the top bar and with photos |
| <picture><img src="https://img.shields.io/badge/Screensaver-7C3AED?style=flat-square" alt="Screensaver"></picture> | Pictures load at screen size and need far less memory |
| <picture><img src="https://img.shields.io/badge/Screensaver-7C3AED?style=flat-square" alt="Screensaver"></picture> | When no picture can be loaded it waits before asking again |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Automatic sign-in no longer shows “Loading” forever when the account was removed |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Library and home settings changed on other devices are no longer overwritten |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Pressing OK twice quickly no longer leads nowhere |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Apply to all libraries really changes all of them, also when you leave the page at once, and the music lists too |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Clearing the image cache no longer freezes the interface |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Opening Ephyro again no longer shows the settings from before on top |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | The home screen only offers rows that show something |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Clock in the player says when Show clock has turned it off |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Sliders: every quick key press counts, also on slow devices |
| <picture><img src="https://img.shields.io/badge/Sign--in-0891B2?style=flat-square" alt="Sign-in"></picture> | Cancelling a sign-in no longer leaves the app stuck on the start screen |
| <picture><img src="https://img.shields.io/badge/Sign--in-0891B2?style=flat-square" alt="Sign-in"></picture> | A server that cannot be reached is reported as such, not as a wrong sign-in |
| <picture><img src="https://img.shields.io/badge/Sign--in-0891B2?style=flat-square" alt="Sign-in"></picture> | Leaving the sign-in page no longer signs you in later |
| <picture><img src="https://img.shields.io/badge/Sign--in-0891B2?style=flat-square" alt="Sign-in"></picture> | Quick Connect survives short outages and gets a new code when the old one expires |
| <picture><img src="https://img.shields.io/badge/Sign--in-0891B2?style=flat-square" alt="Sign-in"></picture> | The last audio and subtitle language no longer carries over to the next account |
| <picture><img src="https://img.shields.io/badge/Sign--in-0891B2?style=flat-square" alt="Sign-in"></picture> | If the Wi-Fi is not back yet after waking up, the users follow instead of disappearing |
| <picture><img src="https://img.shields.io/badge/Sign--in-0891B2?style=flat-square" alt="Sign-in"></picture> | While the server is starting up Ephyro no longer asks for the password, and the Quick Connect code stays |
| <picture><img src="https://img.shields.io/badge/Server-0D9488?style=flat-square" alt="Server"></picture> | A server’s new name, version and notice appear right away |
| <picture><img src="https://img.shields.io/badge/Server-0D9488?style=flat-square" alt="Server"></picture> | Signing out while a server is being refreshed is kept |
| <picture><img src="https://img.shields.io/badge/Server-0D9488?style=flat-square" alt="Server"></picture> | An invalid answer on the network no longer breaks the server search |
| <picture><img src="https://img.shields.io/badge/TV_home_screen-9333EA?style=flat-square" alt="TV home screen"></picture> | After signing out the titles of the account disappear from the home screen and the system search |
| <picture><img src="https://img.shields.io/badge/TV_home_screen-9333EA?style=flat-square" alt="TV home screen"></picture> | Titles removed from the watch next row no longer come back after an hour |
| <picture><img src="https://img.shields.io/badge/TV_home_screen-9333EA?style=flat-square" alt="TV home screen"></picture> | Cards no longer appear twice, and Live TV opens Live TV |
| <picture><img src="https://img.shields.io/badge/TV_home_screen-9333EA?style=flat-square" alt="TV home screen"></picture> | Pictures are loaded at card size, which saves a lot of memory |
| <picture><img src="https://img.shields.io/badge/Security-DC2626?style=flat-square" alt="Security"></picture> | Login data in the addresses of IPTV and .strm sources no longer ends up in the log |
| <picture><img src="https://img.shields.io/badge/Security-DC2626?style=flat-square" alt="Security"></picture> | A device in the network that claims to be your server no longer gets the stored sign-ins. After a change of the server address you sign in once more |
| <picture><img src="https://img.shields.io/badge/Security-DC2626?style=flat-square" alt="Security"></picture> | Signing out and removing an account end the session on the server too |
| <picture><img src="https://img.shields.io/badge/Backup-65A30D?style=flat-square" alt="Backup"></picture> | A backup from a newer version is shown as such instead of “none” |
| <picture><img src="https://img.shields.io/badge/Performance-16A34A?style=flat-square" alt="Performance"></picture> | The player is only loaded once something plays, not when the app starts |
| <picture><img src="https://img.shields.io/badge/Performance-16A34A?style=flat-square" alt="Performance"></picture> | While music plays the interface no longer redraws 60 times a second |
| <picture><img src="https://img.shields.io/badge/Performance-16A34A?style=flat-square" alt="Performance"></picture> | After a network dropout album covers and channel logos appear on their own too |
| <picture><img src="https://img.shields.io/badge/Controls-64748B?style=flat-square" alt="Controls"></picture> | After closing a dialog the remote reacts at once |
| <picture><img src="https://img.shields.io/badge/Updates-3B82F6?style=flat-square" alt="Updates"></picture> | A second attempt no longer reports “cancelled” by mistake |

</details>

## 1.0.3

- Fire TV Stick and other devices with Android 7: covers in the libraries no longer lie on top of each other, whatever size the interface and pictures are set to

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-2.svg" alt="2 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | On devices with Android 7, such as a Fire TV Stick with Fire OS 6, the covers no longer lie on top of each other when the interface size is not 100 % |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | In the horizontal grid all rows fit the screen even with a very small interface, small banners and titles |

</details>

## 1.0.2

- Resume and skip right away: the next episode now always starts from the beginning
- Music: the card of the playing song shows its progress again
- When something goes wrong, Ephyro now says so: a message appears when loading, playing, a favorite or the watched mark fails

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-8.svg" alt="8 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Resuming an episode and skipping to the next one right away now starts it from the beginning. The saved position of the old episode could end up in the new one |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Cinema intros also play before films from the start when a rewind before resuming is set |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | The card of the playing song shows its progress again, also while paused. It can be hidden under “Badges” |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | In the trailer row OK plays the trailer directly again instead of opening its own page first |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | For long seasons only the next 20 episodes are loaded instead of the whole season |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Home rows, TV guide, skip length and library settings are kept even when the settings are closed right away |
| <picture><img src="https://img.shields.io/badge/General-64748B?style=flat-square" alt="General"></picture> | When a title can't be loaded or played, or a favorite or watched mark can't be changed, a message now says so. Until now nothing happened |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | After an update from a version before 1.0 the very first page already has the usual size |

</details>

## 1.0.1

- Full speed right after an update: on Android 7 to 11 (Fire OS 6 to 8) Ephyro has itself compiled completely once in the background, instead of running slower until the following night

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-1.svg" alt="1 bug fix – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Moving left and right no longer makes the grid slide up a little and back with every step |

</details>

## 1.0.0

- Rebuilt from the ground up: the old TV library Leanback is gone, every page runs on Jetpack Compose, Ephyro's own code is entirely Kotlin
- Much smoother: browsing movies, the longest freeze drops from 620 to 98 ms, the home screen drops over 60 % fewer frames
- One new player instead of two, with three styles: pausing shows the description, formats and chapters or the next episodes, one press of OK plays on
- Libraries finish loading in the background; the letter rail jumps to the title at once instead of filtering the list
- Details pages, music, TV guide and sign-in rebuilt, long playlists open at once
- Technical details show whether a file plays directly or is converted and why, plus Dolby Vision profile, HDR10+, aspect ratio, runtime and more
- Four color themes paint the whole app and switch at once, new is Black for OLED TVs
- Focus frame, badges on the covers and eight clock styles with their own size and color, badges set separately for each kind of media
- The interface can be made as small as 50 %, separate sizes for each row of the home screen and of music, for chapters and “More like this”
- The top bar, the page the app opens with, and the buttons and rows of the details page can be reordered and hidden
- Optional spoiler protection: picture and description of unwatched episodes stay hidden
- Back up your settings with your user on the server and load them on another device
- Screensaver with burn-in protection and its own clock, time zone of your choice
- Context menu and PLAY key now also in favorites, search and overviews
- New installations start with a revised look. Updates keep their settings, but two things look different: the badges on the covers, and the home screen starts with recently added titles if its rows were never changed. Both can be changed in the settings

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-65.svg" alt="65 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | “Play first unwatched” shows its error message on a server error instead of crashing the app |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | After “Mark as played” or “Favorite” the card shows the new state even on a slow connection; moving on right away updates the right card (with “unwatched only” it disappears) |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | When marking as watched or favorite removes another card from a filtered overview, the counter keeps showing the position of the focused card |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | After returning from a details page, items watched or unfavorited meanwhile leave filtered views and new titles appear |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | After a load error, Down/Right at the end of the grid loads again, and a library that stayed empty loads again when you come back to it |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Library settings are no longer lost after a failed load, opening a library no longer freezes briefly |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | The counter in the bottom right is stacked with a divider and no longer touches covers |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | The selected card is no longer clipped in the rows of details, search and favorites |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Pressing OK twice on a library or title opens or starts it only once |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Covers of a different shape (square albums with the thumbnail image type, episodes in mixed folders) are centred in their place and no longer cover their neighbours |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Right of the last card in an unfilled row the focus no longer jumps diagonally up but goes to the letter bar |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | When the server answers too slowly on opening, the library no longer stays empty but asks again by itself |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | Clicking a channel, chapter, recording or directly starting video and pressing Back right away no longer starts playback afterwards |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | Play, Shuffle and Instant Mix show a message on a server error instead of closing the app |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | One press of OK goes on playing from every pause screen, it took two before |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | "Pause" from the phone no longer resumes a paused video, and "resume" no longer pauses a playing one |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | Music starts at normal speed again after a film that was played faster |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | Changing quality, audio or subtitles while paused keeps the video paused |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | No more black player when coming back after leaving with the home button |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | The resume position is saved on the server all along and survives power cuts, crashes and lost Wi-Fi |
| <picture><img src="https://img.shields.io/badge/Playback-EF4444?style=flat-square" alt="Playback"></picture> | Starting a deleted title from the phone shows a message instead of crashing |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | On 31 December the guide, date picker, program popup and schedule show 1 January as “Tomorrow” and the following days as weekdays instead of plain dates |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | The channel count and filter description below the guide appear in the app language instead of always in English |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | “Previous channel” goes to the right channel even after a retry or opening a channel twice; without a previous channel the button does nothing instead of ending playback |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | After switching profiles, live TV only knows the channels of the new profile |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | Overview and recordings are up to date when you come back |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | A scheduled recording without a start time no longer crashes Ephyro |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | A cancelled recording no longer reappears when you come back |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | Recording a single broadcast works now (the server always refused it before), refused recordings are reported |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | The window of a broadcast is readable, texts and buttons no longer stick out |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | "Mark live broadcasts" takes effect now, wrong German option names corrected |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | TV guide: programs stay when the server does not answer while refreshing, and holding up/down no longer runs away from the selection |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | Cancelling a recording no longer removes the running program from “On now” |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | The Y button of a gamepad opens the guide with live TV only, no longer on top of a film |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | Channels whose audio track the server does not number (M3U without probing) no longer restart endlessly |
| <picture><img src="https://img.shields.io/badge/Live_TV-F59E0B?style=flat-square" alt="Live TV"></picture> | The “repeat” badge on the page of a program no longer wraps letter by letter |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | Without a connection the home screen no longer crashes but shows its last state and asks again by itself |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | “Next up” shows right away on start from the cache |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | The header shows new data right after a refresh |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | New libraries show up on the open home screen, coming back from a title always lands on the same card |
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | Descriptions no longer show Markdown characters |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | "Continue watching" stays right after changing watched or the version; Back after an episode shows the right episode again |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | Deleting always hits the chosen title, and the question names it |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Music no longer sets playback markers that could make a series details page jump to an earlier episode; a sleep timer set in a video no longer pauses music |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | “Now playing” shows added tracks at once, seeking while paused starts at the right place |
| <picture><img src="https://img.shields.io/badge/Overviews-14B8A6?style=flat-square" alt="Overviews"></picture> | “Last played” in music refreshes after listening |
| <picture><img src="https://img.shields.io/badge/Overviews-14B8A6?style=flat-square" alt="Overviews"></picture> | Genres and letters only load the rows close by instead of all at once |
| <picture><img src="https://img.shields.io/badge/Overviews-14B8A6?style=flat-square" alt="Overviews"></picture> | When the server does not answer, rows load by themselves once it is back |
| <picture><img src="https://img.shields.io/badge/Overviews-14B8A6?style=flat-square" alt="Overviews"></picture> | When a row is added the others no longer vanish for a moment, the selection stays |
| <picture><img src="https://img.shields.io/badge/Overviews-14B8A6?style=flat-square" alt="Overviews"></picture> | “By letter” no longer crashes in languages with a repeated letter in the alphabet |
| <picture><img src="https://img.shields.io/badge/Search-F43F5E?style=flat-square" alt="Search"></picture> | Submitting during the typing pause searches at once |
| <picture><img src="https://img.shields.io/badge/Search-F43F5E?style=flat-square" alt="Search"></picture> | A second voice search with the same text moves into the results again |
| <picture><img src="https://img.shields.io/badge/Navigation-6366F1?style=flat-square" alt="Navigation"></picture> | When not all categories fit in the top bar it fades out softly instead of being cut off |
| <picture><img src="https://img.shields.io/badge/Navigation-6366F1?style=flat-square" alt="Navigation"></picture> | Libraries in the top bar appear at once and no longer vanish after a network error |
| <picture><img src="https://img.shields.io/badge/Navigation-6366F1?style=flat-square" alt="Navigation"></picture> | The top bar starts at the button of the open page |
| <picture><img src="https://img.shields.io/badge/Navigation-6366F1?style=flat-square" alt="Navigation"></picture> | At the right end of a short row the focus no longer jumps to the top |
| <picture><img src="https://img.shields.io/badge/Sign_in-22C55E?style=flat-square" alt="Sign in"></picture> | A wrong password now says so instead of "Unable to connect to server" |
| <picture><img src="https://img.shields.io/badge/Sign_in-22C55E?style=flat-square" alt="Sign in"></picture> | The Quick Connect code stays the same when switching to the password and back, a cancelled sign in no longer signs anyone in later |
| <picture><img src="https://img.shields.io/badge/Sign_in-22C55E?style=flat-square" alt="Sign in"></picture> | The network search shows that it is running and only then says "none found"; a new profile picture also reaches the list of users |
| <picture><img src="https://img.shields.io/badge/Sign_in-22C55E?style=flat-square" alt="Sign in"></picture> | No more crash when adding a server that answers only in part |
| <picture><img src="https://img.shields.io/badge/Settings-64748B?style=flat-square" alt="Settings"></picture> | Image type and grid direction of a library are no longer lost on a slow server |
| <picture><img src="https://img.shields.io/badge/Screensaver-A855F7?style=flat-square" alt="Screensaver"></picture> | An invalid image placeholder (BlurHash) from the server no longer crashes the screensaver |
| <picture><img src="https://img.shields.io/badge/Screensaver-A855F7?style=flat-square" alt="Screensaver"></picture> | The in-app screensaver still starts after leaving and reopening the app |
| <picture><img src="https://img.shields.io/badge/Photos-84CC16?style=flat-square" alt="Photos"></picture> | The photo viewer no longer hangs when the server fails to deliver a photo, and the slideshow does not start twice |
| <picture><img src="https://img.shields.io/badge/Interface-D946EF?style=flat-square" alt="Interface"></picture> | The profile picture at the top left is sharp instead of pixelated |

</details>

## 0.7.0

- Settings reorganised: "Check for updates" at the very top, below it Appearance, Playback and account, and App
- When a new version is out, an "Update" hint appears in the top bar next to the settings
- Cover size per library from 50 to 200 % in fine steps, on top of the fixed sizes and for all libraries at once if you like
- Home screen scrolls more smoothly: the shading costs about 20 % less graphics work, the header waits until the selection settles

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-3.svg" alt="3 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | The selected card in the technical details shows its rounded frame instead of a grey box and no longer touches its neighbour |
| <picture><img src="https://img.shields.io/badge/Details_page-0EA5E9?style=flat-square" alt="Details page"></picture> | Clock and now-playing chip no longer sit on top of the covers when scrolling down the details page |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | More space between the filter bar and the covers, the covers no longer stick to the filters |

</details>

## 0.6.0

- Backdrop can be turned on or off for each home row and each library, for example only for "Latest in Movies"
- New "Details page" settings: cast on/off and in four sizes, chapters on/off, technical details, backdrop
- Play trailers from the internet with the app of your choice, such as SmartTube or YouTube, or ask every time
- More room in the library: the same margin left and right, lined up with the title, vertical and horizontal alike

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-1.svg" alt="1 bug fix – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Collections no longer slide sideways at the last column, all covers fit the width |

</details>

## 0.5.0

- Libraries sit right in the top bar, "My Media" on the home screen only if you want it
- Interface size adjustable from 80 to 120 %, the library grows and shrinks with it
- Cinema-style detail page: sharp backdrop, title logo, all details in one column and technical details as clear cards per track
- More to adjust: round or square covers, gap between covers, backdrop per home row and a separate switch for detail pages
- The library scrolls much more smoothly, especially on weaker Fire TV devices

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-2.svg" alt="2 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Down in the bottom row of the library no longer jumps into the letter bar |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | The vertical library no longer slides sideways at the last column, all covers fit the width exactly |

</details>

## 0.4.0

- New "Deep Sea" design: night-blue background, round buttons in lavender and violet, a subtle frame around the selected title
- New "Favorites" tab between Home and Search: all favorites in one place, one row per kind
- Library with chips for sorting, unwatched, favorites, genre and A–Z, plus a letter rail on the right to jump
- Detail page with a wide "Resume from 29:18" button, for series with the next episode, such as "Continue S1:E2"
- Player with a violet progress bar and round buttons

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-2.svg" alt="2 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | No more semi-transparent grey box behind the timeline when it is selected |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | The selected cover is no longer cut off at the top edge in the library, on the home screen and on the detail page |

</details>

## 0.3.0

- Skip with left/right on the remote, directly and without going through the bar, with a preview image of the target position
- Sleep timer: pauses after 15 to 90 minutes or at the end of the episode
- When paused, only a slim bar with title, position and end time instead of all buttons
- The home screen shows up at once from the cache and refreshes afterwards
- Smaller app: 18 instead of 30 MB, now for ARM devices only (every Fire TV, Google TV and Android TV box of recent years)

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-4.svg" alt="4 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Left/right on the remote skips back and forward directly while the bar is hidden (also repeatedly and when held), instead of only showing the bar |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | "Play all", shuffle and playlists take up to 500 instead of 150 titles |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Seeking on the bar no longer leaves the video paused: the position is taken after 4 seconds without a key press or with Play |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Night mode for audio (Playback › Advanced) now has an audible effect: quiet parts louder, loud parts quieter, speech slightly lifted; before, the lift was 100 times too weak |

</details>

## 0.2.1

- Fixed many causes of crashes and hangs: short network drops, closing screens quickly, switching channels and titles quickly
- Music: shuffle plays every track exactly once, the queue no longer gets duplicate tracks
- Better protection: no access keys in backups and the system log anymore, search suggestions only for the system search

<details>
<summary><picture><img align="absmiddle" src="https://cdn.jsdelivr.net/gh/Hiarni/Ephyro@main/docs/badges/fix-en-24.svg" alt="24 bug fixes – Show list"></picture></summary>

<br>

| Area | What is better now |
|:--|:--|
| <picture><img src="https://img.shields.io/badge/Home-8B5CF6?style=flat-square" alt="Home"></picture> | The “Home” button no longer stacks home screens in memory |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | After sorting or jumping to a letter, the grid only shows matching titles |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | Libraries open without the risk of the app freezing |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | A failed prefetch no longer overwrites the sorting on the server with defaults |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | “Continue watching” and “Last played” in libraries are no longer empty |
| <picture><img src="https://img.shields.io/badge/Library-3B82F6?style=flat-square" alt="Library"></picture> | With “Unwatched”, a film you just watched disappears from the grid |
| <picture><img src="https://img.shields.io/badge/Series-14B8A6?style=flat-square" alt="Series"></picture> | “Next episodes” start at the right episode, also with absolute numbering |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | After “Skip outro” or a quick seek before “Next”, the next episode counts as watched again |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | If the server can't provide the stream, playback shows why instead of a black screen |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | With “Still watching?” on and “Next up” off, the next episode starts again |
| <picture><img src="https://img.shields.io/badge/Playback-F59E0B?style=flat-square" alt="Playback"></picture> | Seek previews use much less memory, no crash on low-RAM devices |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Shuffle plays every track exactly once and no longer stops halfway |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | No duplicate tracks or crashes when the track changes; “Next” is no longer greyed out in shuffle, also in the system controls |
| <picture><img src="https://img.shields.io/badge/Music-EC4899?style=flat-square" alt="Music"></picture> | Less background load: the music progress only runs while playing |
| <picture><img src="https://img.shields.io/badge/Live_TV-10B981?style=flat-square" alt="Live TV"></picture> | Quick channel switching no longer starts the previous channel or blocks a tuner |
| <picture><img src="https://img.shields.io/badge/Live_TV-10B981?style=flat-square" alt="Live TV"></picture> | The guide shows programs on the very first open |
| <picture><img src="https://img.shields.io/badge/Live_TV-10B981?style=flat-square" alt="Live TV"></picture> | No transcoding notice on every channel switch |
| <picture><img src="https://img.shields.io/badge/Live_TV-10B981?style=flat-square" alt="Live TV"></picture> | No duplicate channels when paging quickly in the guide |
| <picture><img src="https://img.shields.io/badge/Live_TV-10B981?style=flat-square" alt="Live TV"></picture> | The filtered guide also works with many channels |
| <picture><img src="https://img.shields.io/badge/Security-EF4444?style=flat-square" alt="Security"></picture> | Subtitle addresses are logged without the access key |
| <picture><img src="https://img.shields.io/badge/Security-EF4444?style=flat-square" alt="Security"></picture> | Android backup no longer includes access keys (after a restore, add the server once more) |
| <picture><img src="https://img.shields.io/badge/Security-EF4444?style=flat-square" alt="Security"></picture> | Search suggestions are only readable by the system search |
| <picture><img src="https://img.shields.io/badge/General-64748B?style=flat-square" alt="General"></picture> | Short network drops no longer close the app (favorite, watched, playlist, genres, next episode, lyrics) |
| <picture><img src="https://img.shields.io/badge/General-64748B?style=flat-square" alt="General"></picture> | Details page and in-player guide no longer crash when closed quickly |

</details>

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
