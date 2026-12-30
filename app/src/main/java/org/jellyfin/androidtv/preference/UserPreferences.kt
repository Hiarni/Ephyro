package org.jellyfin.androidtv.preference

import android.content.Context
import android.content.SharedPreferences
import org.jellyfin.androidtv.preference.constant.AVCLevel
import org.jellyfin.androidtv.preference.constant.AppTheme
import org.jellyfin.androidtv.preference.constant.AudioBehavior
import org.jellyfin.androidtv.preference.constant.BackdropBehavior
import org.jellyfin.androidtv.preference.constant.BitstreamAudioMode
import org.jellyfin.androidtv.preference.constant.BufferLength
import org.jellyfin.androidtv.preference.constant.CardBadgeColor
import org.jellyfin.androidtv.preference.constant.CardBadgeCountFrom
import org.jellyfin.androidtv.preference.constant.CardBadgeOpacity
import org.jellyfin.androidtv.preference.constant.CardBadgePosition
import org.jellyfin.androidtv.preference.constant.CardBadgeShape
import org.jellyfin.androidtv.preference.constant.CardBadgeSize
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.preference.constant.ClockHours
import org.jellyfin.androidtv.preference.constant.ClockStyle
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.preference.constant.HEVCLevel
import org.jellyfin.androidtv.preference.constant.HdrOverrideMode
import org.jellyfin.androidtv.preference.constant.NextUpBehavior
import org.jellyfin.androidtv.preference.constant.PlayerChapterMarks
import org.jellyfin.androidtv.preference.constant.PlayerControlsStyle
import org.jellyfin.androidtv.preference.constant.PlayerDim
import org.jellyfin.androidtv.preference.constant.PlayerEndTime
import org.jellyfin.androidtv.preference.constant.PlayerHideAfter
import org.jellyfin.androidtv.preference.constant.PlayerPauseView
import org.jellyfin.androidtv.preference.constant.RefreshRateSwitchingBehavior
import org.jellyfin.androidtv.preference.constant.StillWatchingBehavior
import org.jellyfin.androidtv.preference.constant.TranscodeBehavior
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.androidtv.ui.base.badge.CardBadgeCategory
import org.jellyfin.androidtv.ui.base.badge.CardBadgeHidden
import org.jellyfin.androidtv.ui.base.badge.CardBadgeKind
import org.jellyfin.androidtv.ui.base.clock.CLOCK_HUE_DEFAULT
import org.jellyfin.androidtv.ui.base.clock.CLOCK_SIZE_DEFAULT
import org.jellyfin.androidtv.ui.base.clock.ClockPreferences
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.androidtv.ui.playback.segment.toMediaSegmentActionsString
import org.jellyfin.androidtv.util.defaultSharedPreferences
import org.jellyfin.preference.booleanPreference
import org.jellyfin.preference.enumPreference
import org.jellyfin.preference.floatPreference
import org.jellyfin.preference.intPreference
import org.jellyfin.preference.longPreference
import org.jellyfin.preference.store.SharedPreferenceStore
import org.jellyfin.preference.stringPreference
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentType
import kotlin.time.Duration.Companion.minutes

/**
 * User preferences are configurable by the user and change behavior of the application.
 * When changing preferences migration should be added to the init function.
 *
 * @param context Context to get the SharedPreferences from
 */
class UserPreferences(context: Context) : SharedPreferenceStore(
	sharedPreferences = context.defaultSharedPreferences
) {
	companion object {
		/* Display */
		/**
		 * Select the app theme
		 */
		var appTheme = enumPreference("app_theme", AppTheme.DARK)

		/**
		 * Light mode for weak devices: no crossfades, no blurred placeholders, no blurred backdrops
		 */
		var lightModeEnabled = booleanPreference("light_mode_enabled", false)

		/**
		 * Size of the selected cover in percent and whether pages and pictures change softly (see MotionSettings)
		 */
		var cardZoom = intPreference("card_zoom_percent", 120)
		var transitionsEnabled = booleanPreference("transitions_enabled", false)

		/**
		 * Hide picture and description of episodes that were not watched yet (see Spoilers)
		 */
		var hideSpoilers = booleanPreference("hide_spoilers", false)

		/**
		 * Behavior of app background while browsing
		 */
		var backdropBehavior = enumPreference("backdrop_behavior", BackdropBehavior.BACKDROP_WITH_BLUR)

		/* Playback - General*/
		/**
		 * Maximum bitrate in megabit for playback.
		 */
		var maxBitrate = stringPreference("pref_max_bitrate", "100")

		/**
		 * Auto-play next item
		 */
		var mediaQueuingEnabled = booleanPreference("pref_enable_tv_queuing", true)

		/**
		 * Enable the next up screen or not
		 */
		var nextUpBehavior = enumPreference("next_up_behavior", NextUpBehavior.EXTENDED)

		/** After a film that belongs to a series: show its next part. */
		var nextFilmPart = booleanPreference("next_film_part", true)

		/**
		 * Films (and other videos) and episodes watched to the end are marked as watched, see marksWatched
		 */
		var markFilmsWatched = booleanPreference("mark_films_watched", true)
		var markEpisodesWatched = booleanPreference("mark_episodes_watched", true)

		/**
		 * Next up timeout before playing next item
		 * Stored in milliseconds
		 */
		var nextUpTimeout = intPreference("next_up_timeout", 1000 * 7)

		/**
		 * Duration in seconds to subtract from resume time
		 */
		var resumeSubtractDuration = stringPreference("pref_resume_preroll", "0")

		/**
		 * Enable cinema mode
		 */
		var cinemaModeEnabled = booleanPreference("pref_enable_cinema_mode", true)

		/**
		 * Enable still watching
		 */
		var stillWatchingBehavior = enumPreference("enable_still_watching", StillWatchingBehavior.DISABLED)

		/* Playback - Video */
		/**
		 * Whether to use an external playback application or not.
		 */
		var useExternalPlayer = booleanPreference("external_player", false)

		/**
		 * Component name for the external playback application.
		 */
		var externalPlayerComponentName = stringPreference("external_player_component", "")

		/**
		 * Change refresh rate to match media when device supports it
		 */
		var refreshRateSwitchingBehavior = enumPreference("refresh_rate_switching_behavior", RefreshRateSwitchingBehavior.DISABLED)

		/**
		 * Whether ExoPlayer should prefer FFmpeg renderers to core ones.
		 */
		var preferExoPlayerFfmpeg = booleanPreference("exoplayer_prefer_ffmpeg", defaultValue = false)

		/**
		 * User defined AVC level override. AUTO uses device-reported capabilities.
		 */
		var userAVCLevel = enumPreference("user_avc_level", AVCLevel.AUTO)

		/**
		 * User defined HEVC level override. AUTO uses device-reported capabilities.
		 */
		var userHEVCLevel = enumPreference("user_hevc_level", HEVCLevel.AUTO)

		/**
		 * Playback buffer size preset.
		 */
		var bufferLength = enumPreference("buffer_length", BufferLength.AUTO)

		/**
		 * Tunneled video playback (picture and sound handed to the TV chip together)
		 */
		var tunnelingEnabled = booleanPreference("tunneling_enabled", false)

		/**
		 * Whether the server may, must or must not transcode
		 */
		var transcodeBehavior = enumPreference("transcode_behavior", TranscodeBehavior.AUTO)

		/* Playback - Audio related */
		/**
		 * Preferred behavior for audio streaming.
		 */
		var audioBehaviour = enumPreference("audio_behavior", AudioBehavior.DIRECT_STREAM)

		/**
		 * Preferred behavior for audio streaming.
		 */
		var audioNightMode = enumPreference("audio_night_mode", false)

		/**
		 * By how many milliseconds the sound of videos comes later than the picture, earlier when negative
		 */
		var audioDelay = intPreference("audio_delay_ms", 0)

		/**
		 * AC3 bitstream device profile override.
		 */
		var bitstreamAc3 = enumPreference("bitstream_ac3_mode", BitstreamAudioMode.AUTO)

		/**
		 * EAC3 bitstream device profile override.
		 */
		var bitstreamEac3 = enumPreference("bitstream_eac3_mode", BitstreamAudioMode.AUTO)

		/**
		 * DTS bitstream device profile override.
		 */
		var bitstreamDts = enumPreference("bitstream_dts_mode", BitstreamAudioMode.AUTO)

		/**
		 * TrueHD bitstream device profile override.
		 */
		var bitstreamTrueHd = enumPreference("bitstream_truehd_mode", BitstreamAudioMode.AUTO)

		/**
		 * HDR10 device profile override.
		 */
		var hdr10Override = enumPreference("hdr10_override", HdrOverrideMode.AUTO)

		/**
		 * HDR10+ device profile override.
		 */
		var hdr10PlusOverride = enumPreference("hdr10_plus_override", HdrOverrideMode.AUTO)

		/**
		 * Dolby Vision Profile 5 device profile override.
		 */
		var doviProfile5Override = enumPreference("dovi_profile_5_override", HdrOverrideMode.AUTO)

		/**
		 * Dolby Vision Profile 7 device profile override.
		 */
		var doviProfile7Override = enumPreference("dovi_profile_7_override", HdrOverrideMode.AUTO)

		/**
		 * Dolby Vision Profile 8 device profile override.
		 */
		var doviProfile8Override = enumPreference("dovi_profile_8_override", HdrOverrideMode.AUTO)

		/* Live TV */
		/**
		 * Use direct play
		 */
		var liveTvDirectPlayEnabled = booleanPreference("pref_live_direct", true)

		/* Developer options */
		/**
		 * Show additional debug information
		 */
		var debuggingEnabled = booleanPreference("pref_enable_debug", false)

		/**
		 * When to show the clock.
		 */
		var clockBehavior = enumPreference("pref_clock_behavior", ClockBehavior.ALWAYS)

		/**
		 * Id of the time zone chosen for the app, empty for the one of the device. Set with AppTimeZone.choose, which
		 * starts the app again.
		 */
		var timeZone = stringPreference("pref_time_zone", "")

		/**
		 * The buttons at the top: their order and which are hidden (see ToolbarSettings)
		 */
		var toolbarOrder = stringPreference("toolbar_order", "")
		var toolbarHidden = stringPreference("toolbar_hidden", "")

		/**
		 * What the app opens with: "home", "favorites" or the id of a library (see StartView)
		 */
		var startView = stringPreference("start_view", "home")

		/**
		 * Look of the clock on the screens and in the player, and of the one in the screensaver
		 */
		val clockLook = ClockPreferences(
			style = enumPreference("clock_style", ClockStyle.BOLD),
			date = booleanPreference("clock_date", true),
			seconds = booleanPreference("clock_seconds", false),
			hours = enumPreference("clock_hours", ClockHours.DEVICE),
			size = intPreference("clock_size", 110),
			color = enumPreference("clock_color", FocusFrameColor.GOLD),
			hue = intPreference("clock_hue", CLOCK_HUE_DEFAULT),
		)
		val screensaverClockLook = ClockPreferences(
			style = enumPreference("screensaver_clock_style", ClockStyle.PLAIN),
			date = booleanPreference("screensaver_clock_date", true),
			seconds = booleanPreference("screensaver_clock_seconds", false),
			hours = enumPreference("screensaver_clock_hours", ClockHours.DEVICE),
			size = intPreference("screensaver_clock_size", 200),
			color = enumPreference("screensaver_clock_color", FocusFrameColor.GOLD),
			hue = intPreference("screensaver_clock_hue", CLOCK_HUE_DEFAULT),
		)

		/**
		 * Enable series thumbnails in home screen rows
		 */
		var seriesThumbnailsEnabled = booleanPreference("pref_enable_series_thumbnails", true)

		/**
		 * Maximum days since last watch to show an item in next up.
		 * Set to 0 to disable (no cutoff).
		 */
		var homeNextUpMaxDays = intPreference("home_next_up_max_days", 0)

		/**
		 * Subtitles foreground color
		 */
		var subtitlesBackgroundColor = longPreference("subtitles_background_color", 0x00FFFFFF)

		/**
		 * Subtitles bold text
		 */
		var subtitlesTextWeight = intPreference("subtitles_text_weight", 400)

		/**
		 * Subtitles foreground color
		 */
		var subtitlesTextColor = longPreference("subtitles_text_color", 0xFFFFFFFF)

		/**
		 * Subtitles stroke color
		 */
		var subtitleTextStrokeColor = longPreference("subtitles_text_stroke_color", 0xFF000000)

		/**
		 * Subtitles font size
		 */
		var subtitlesTextSize = floatPreference("subtitles_text_size", 24f)

		/**
		 * Subtitles offset
		 */
		var subtitlesOffsetPosition = floatPreference("subtitles_offset_position", 0.08f)

		/**
		 * Show screensaver in app
		 */
		var screensaverInAppEnabled = booleanPreference("screensaver_inapp_enabled", true)

		/**
		 * Timeout before showing the screensaver in app, depends on [screensaverInAppEnabled].
		 */
		var screensaverInAppTimeout = longPreference("screensaver_inapp_timeout", 5.minutes.inWholeMilliseconds)

		/**
		 * Age rating used to filter items in the screensaver. Use -1 to disable (omits parameter from requests).
		 */
		var screensaverAgeRatingMax = intPreference("screensaver_agerating_max", 0)

		/**
		 * Whether items shown in the screensaver are required to have an age rating set.
		 */
		var screensaverAgeRatingRequired = booleanPreference("screensaver_agerating_required", true)

		/**
		 * Delay when starting video playback after loading the video player.
		 */
		var videoStartDelay = longPreference("video_start_delay", 0)

		/**
		 * The actions to take for each media segment type. Managed by the [MediaSegmentRepository].
		 */
		var mediaSegmentActions = stringPreference(
			key = "media_segment_actions",
			defaultValue = mapOf(
				MediaSegmentType.INTRO to MediaSegmentAction.ASK_TO_SKIP,
				MediaSegmentType.OUTRO to MediaSegmentAction.SKIP,
			).toMediaSegmentActionsString()
		)

		/**
		 * Preferred behavior for player aspect ratio (zoom mode).
		 */
		var playerZoomMode = enumPreference("player_zoom_mode", ZoomMode.FIT)

		/**
		 * Controls of the video player. The names of the buttons are those of PlayerButton; "shown" is empty for the default set
		 * and "-" for none.
		 */
		var playerControlsStyle = enumPreference("player_controls_style", PlayerControlsStyle.INFO)
		var playerPauseView = enumPreference("player_pause_view", PlayerPauseView.STYLE)
		var playerHideAfter = enumPreference("player_hide_after", PlayerHideAfter.MEDIUM)
		var playerStayWhilePaused = booleanPreference("player_stay_while_paused", true)

		/** Seconds the video goes back when it goes on after a pause. */
		var playerPauseRewind = intPreference("player_pause_rewind", 0)
		var playerDim = enumPreference("player_dim", PlayerDim.MEDIUM)
		var playerEndTime = enumPreference("player_end_time", PlayerEndTime.REMAINING)
		var playerClock = booleanPreference("player_clock", true)
		var playerChapterMarks = enumPreference("player_chapter_marks", PlayerChapterMarks.NOTCHES_PREVIEW)
		var playerSeekPreview = booleanPreference("player_seek_preview", true)
		var playerButtonsOrder = stringPreference("player_buttons_order", "")
		var playerButtonsShown = stringPreference("player_buttons_shown", "")

		/**
		 * Enable libass.
		 */
		var assDirectPlay = booleanPreference("libass_enabled", false)

		/**
		 * Always burn in subtitles when transcoding.
		 */
		var subtitlesBurnDuringTranscode = booleanPreference("subtitles_burn_during_transcode", false)

		/**
		 * Enable PGS subtitle direct-play.
		 */
		var pgsDirectPlay = booleanPreference("pgs_enabled", true)

		/**
		 * Enable the use of software-based codecs.
		 */
		var softwareCodecsEnabled = booleanPreference("software_codecs_enabled", true)

		/**
		 * Stores the interval for the photo player.
		 */
		var photoPlayerPresentationDelay = longPreference("photo_player_presentation_delay", 8000)

		/**
		 * Integrate with androidx.tvprovider for the Android TV home screen.
		 */
		var tvProviderEnabled = booleanPreference("tv_provider_enabled", true)

		/**
		 * Allow fMP4 transcoding.
		 *
		 * Temporary preference for the 0.20.z branch because Media3 1.11.1 fails to parse fMP4 segments with negative decode timestamps.
		 */
		var fmp4TranscodingEnabled = booleanPreference("fmp4_transcoding_enabled", false)

		/**
		 * Show the "My media" row of library tiles on the home screen. Off by default, the libraries are in the toolbar.
		 */
		var homeLibraryTilesEnabled = booleanPreference("home_library_tiles_enabled", false)

		/** OK on a title in "Continue watching" on the home screen starts it right away; its page is in the card's menu then. */
		var homeResumeStarts = booleanPreference("home_resume_starts", true)

		/**
		 * Size of the whole interface in percent, see [org.jellyfin.androidtv.util.UiScale].
		 */
		var uiScalePercent = intPreference("ui_scale_percent", 75)

		/**
		 * Rounded corners on covers, off draws plain rectangular covers
		 */
		var coverRoundedCorners = booleanPreference("cover_rounded_corners", false)

		/**
		 * Sharp backdrop on details pages, independent of the backdrop setting for the other pages
		 */
		var detailsBackdropEnabled = booleanPreference("details_backdrop_enabled", true)

		/**
		 * Video, audio and subtitle tracks at the bottom of details pages
		 */
		var techDetailsEnabled = booleanPreference("tech_details_enabled", true)

		/**
		 * Cast and crew row on details pages, the height of its cards in dp, and circles instead of upright pictures
		 */
		var castEnabled = booleanPreference("details_cast_enabled", false)
		var castSize = intPreference("details_cast_size_dp", 100)
		var castRound = booleanPreference("details_cast_round", false)

		/**
		 * Chapters row on details pages, and the height of its cards in dp
		 */
		var chaptersEnabled = booleanPreference("details_chapters_enabled", true)
		var chapterSize = intPreference("details_chapter_size_dp", 95)

		/**
		 * Height of the cards of similar titles on details pages in dp
		 */
		var similarSize = intPreference("details_similar_size_dp", 150)

		/**
		 * App for trailers from the internet: "" lets Android decide, "ask" asks every time, otherwise a package name
		 */
		var trailerPlayer = stringPreference("trailer_player", "")

		/**
		 * Gap between covers in rows and library grids, in dp
		 */
		var coverSpacing = intPreference("cover_spacing_dp", 8)

		/**
		 * Look of the frame around the focused card, its colour and the hue of the custom colour (0–359)
		 */
		var focusFrameStyle = enumPreference("focus_frame_style", FocusFrameStyle.HALO)
		var focusFrameColor = enumPreference("focus_frame_color", FocusFrameColor.SCHEME)
		var focusFrameHue = intPreference("focus_frame_hue", 255)

		/**
		 * Badges on the covers: form, size, corner, opacity and when the number of unwatched episodes shows
		 */
		var cardBadgeShape = enumPreference("card_badge_shape", CardBadgeShape.GLASS)
		var cardBadgeSize = enumPreference("card_badge_size", CardBadgeSize.MEDIUM)
		var cardBadgePosition = enumPreference("card_badge_position", CardBadgePosition.TOP_END)
		var cardBadgeOpacity = enumPreference("card_badge_opacity", CardBadgeOpacity.HIGH)
		var cardBadgeCountFrom = enumPreference("card_badge_count_from", CardBadgeCountFrom.TWO)
		var cardBadgeCountCapped = booleanPreference("card_badge_count_capped", false)

		/**
		 * Each kind of badge and the progress bar on its own: shown or not, colour, hue of the custom colour (0–359)
		 */
		var cardBadgeCount = booleanPreference("card_badge_count", true)
		var cardBadgeCountColor = enumPreference("card_badge_count_color", CardBadgeColor.VIOLET)
		var cardBadgeCountHue = intPreference("card_badge_count_hue", 255)
		var cardBadgeWatched = booleanPreference("card_badge_watched", true)
		var cardBadgeWatchedColor = enumPreference("card_badge_watched_color", CardBadgeColor.VIOLET)
		var cardBadgeWatchedHue = intPreference("card_badge_watched_hue", 255)

		/**
		 * What single categories hide, as "category.kind"; the default is that of CardBadgeHidden
		 */
		var cardBadgeHidden = stringPreference("card_badge_hidden", "collections.watched,music.watched,photos.watched")

		var cardBadgeFavorite = booleanPreference("card_badge_favorite", true)
		var cardBadgeFavoriteColor = enumPreference("card_badge_favorite_color", CardBadgeColor.ROSE)
		var cardBadgeFavoriteHue = intPreference("card_badge_favorite_hue", 330)
		var cardProgress = booleanPreference("card_progress", true)
		var cardProgressColor = enumPreference("card_progress_color", CardBadgeColor.VIOLET)
		var cardProgressHue = intPreference("card_progress_hue", 255)

		/**
		 * Home rows that show no backdrop, keys from HomeBackdrop separated by commas
		 */
		var homeBackdropOff = stringPreference("home_backdrop_off", "")

		/**
		 * How many titles the "Recently added" rows show, unless a row has a number of its own in [homeRowLooks]
		 */
		var latestCount = intPreference("latest_count", 50)

		/**
		 * Size, shape and number of the covers of single home rows, see HomeRowLooks
		 */
		var homeRowLooks = stringPreference("home_row_looks", "resume=85/AUTO,nextup=75/AUTO")

		/**
		 * Size of the covers of single rows of the music libraries, stored as [homeRowLooks] is, see MusicRow
		 */
		var musicRowLooks = stringPreference("music_row_looks", "")

		/**
		 * Order and hidden ones of the buttons and rows on the details pages, see DetailLayout. Cast and chapters have
		 * their own switches
		 */
		var detailButtonsOrder = stringPreference("details_buttons_order", "")
		var detailButtonsHidden = stringPreference("details_buttons_hidden", "")
		var detailRowsOrder = stringPreference("details_rows_order", "")
		var detailRowsHidden = stringPreference("details_rows_hidden", "")

		/**
		 * OK on an episode of a series starts it; its page is in the menu then
		 */
		var episodeStarts = booleanPreference("details_episode_starts", false)

		/**
		 * Libraries whose grid shows no backdrop, library ids separated by commas
		 */
		var libraryBackdropOff = stringPreference("library_backdrop_off", "")
	}

	init {
		// Note: Create a single migration per app version
		// Note: Migrations are never executed for fresh installs
		// Note: Old migrations are removed occasionally
		runMigrations {
			// v0.15.z to v0.16.0
			migration(toVersion = 7) {
				// Enable playback rewrite for music
				putBoolean("playback_new_audio", true)
			}

			// v0.17.z to v0.18.0
			migration(toVersion = 8) {
				// Set subtitle background color to black if it was enabled in a previous version
				val subtitlesBackgroundEnabled = it.getBoolean("subtitles_background_enabled", true)
				putLong("subtitles_background_color", if (subtitlesBackgroundEnabled) 0XFF000000L else 0X00FFFFFFL)

				// Set subtitle text stroke color to black if it was enabled in a previous version
				val subtitleStrokeSize = it.getInt("subtitles_stroke_size", 0)
				putLong("subtitles_text_stroke_color", if (subtitleStrokeSize > 0) 0XFF000000L else 0X00FFFFFFL)
			}

			// v0.19.0 to v0.20.0
			migration(toVersion = 9) {
				// Reset subtitle text size as we changed from fractional sizing to absolute sizing
				remove("subtitles_text_size")

				// Set the BackdropBehavior if it was enabled in a previous version
				val backdropEnabled = it.getBoolean("pref_show_backdrop", true)
				putString(
					"backdrop_behavior",
					if (backdropEnabled) BackdropBehavior.BACKDROP_WITH_BLUR.name else BackdropBehavior.DISABLED.name
				)
			}

			// Ephyro 0.7.0 to 1.0.0
			migration(toVersion = 10) {
				migrateWatchedIndicator(it)
			}

			// Test versions of 1.0.0
			migration(toVersion = 11) {
				migrateWatchedEpisodesOnly(it)
			}

			// New defaults in 1.0.0
			migration(toVersion = 12) {
				keepFormerDefaults(it)
			}
		}
	}
}

/** Whether a title of this [kind] is marked as watched when it was played to the end. */
fun UserPreferences.marksWatched(kind: BaseItemKind): Boolean = when (kind) {
	BaseItemKind.MOVIE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO -> this[UserPreferences.markFilmsWatched]
	BaseItemKind.EPISODE -> this[UserPreferences.markEpisodesWatched]
	else -> true
}

private const val LEGACY_WATCHED_INDICATOR = "pref_watched_indicator_behavior"
private const val LEGACY_WATCHED_EPISODES_ONLY = "card_badge_watched_episodes_only"

/** The watched mark hidden in every category but the episodes. */
private val WATCHED_ON_EPISODES_ONLY = CardBadgeCategory.entries
	.filter { it != CardBadgeCategory.EPISODES }
	.fold(CardBadgeHidden.Default) { hidden, category -> hidden.with(category, CardBadgeKind.WATCHED, shown = false) }
	.serialize()

/** What 1.0.0 looked like before its new defaults, for updates from 0.7.0. */
private val FORMER_DEFAULTS: Map<String, Any> = mapOf(
	UserPreferences.clockLook.style.key to ClockStyle.PLAIN.name,
	UserPreferences.clockLook.date.key to false,
	UserPreferences.clockLook.color.key to FocusFrameColor.MOON_WHITE.name,
	UserPreferences.clockLook.size.key to CLOCK_SIZE_DEFAULT,
	UserPreferences.screensaverClockLook.date.key to false,
	UserPreferences.screensaverClockLook.color.key to FocusFrameColor.MOON_WHITE.name,
	UserPreferences.screensaverClockLook.size.key to CLOCK_SIZE_DEFAULT,
	UserPreferences.focusFrameStyle.key to FocusFrameStyle.MOONGLOW.name,
	UserPreferences.focusFrameColor.key to FocusFrameColor.MOON_WHITE.name,
	UserPreferences.cardZoom.key to 115,
	UserPreferences.cardBadgeOpacity.key to CardBadgeOpacity.FULL.name,
	UserPreferences.cardBadgeCountFrom.key to CardBadgeCountFrom.ONE.name,
	UserPreferences.homeRowLooks.key to "",
	UserPreferences.screensaverAgeRatingMax.key to 13,
	UserPreferences.mediaSegmentActions.key to mapOf(
		MediaSegmentType.INTRO to MediaSegmentAction.ASK_TO_SKIP,
		MediaSegmentType.OUTRO to MediaSegmentAction.ASK_TO_SKIP,
	).toMediaSegmentActionsString(),
	UserPreferences.uiScalePercent.key to 100,
	UserPreferences.coverRoundedCorners.key to true,
	UserPreferences.castEnabled.key to true,
	UserPreferences.castSize.key to 130,
	UserPreferences.chapterSize.key to 120,
)

/** The new defaults are for fresh installs: an update writes down the former one of every setting never changed. */
internal fun SharedPreferences.Editor.keepFormerDefaults(preferences: SharedPreferences) {
	for ((key, value) in FORMER_DEFAULTS) {
		if (preferences.contains(key)) continue
		when (value) {
			is Boolean -> putBoolean(key, value)
			is Int -> putInt(key, value)
			is String -> putString(key, value)
		}
	}
}

/** "Watched mark on episodes only" is now set for each category. */
internal fun SharedPreferences.Editor.migrateWatchedEpisodesOnly(preferences: SharedPreferences) {
	if (preferences.getBoolean(LEGACY_WATCHED_EPISODES_ONLY, false)) putString(UserPreferences.cardBadgeHidden.key, WATCHED_ON_EPISODES_ONLY)
	remove(LEGACY_WATCHED_EPISODES_ONLY)
}

/**
 * The former watched indicator setting is now part of the badge settings: hides the number and the watched mark as it
 * did. Only ever hides, so badges already switched off stay off.
 */
internal fun SharedPreferences.Editor.migrateWatchedIndicator(preferences: SharedPreferences) {
	val behavior = preferences.getString(LEGACY_WATCHED_INDICATOR, null)
	if (behavior in setOf("HIDE_UNWATCHED", "EPISODES_ONLY", "NEVER")) putBoolean(UserPreferences.cardBadgeCount.key, false)
	if (behavior == "EPISODES_ONLY") putString(UserPreferences.cardBadgeHidden.key, WATCHED_ON_EPISODES_ONLY)
	if (behavior == "NEVER") putBoolean(UserPreferences.cardBadgeWatched.key, false)
	remove(LEGACY_WATCHED_INDICATOR)
}
