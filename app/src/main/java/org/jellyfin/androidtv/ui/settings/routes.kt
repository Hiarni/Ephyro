package org.jellyfin.androidtv.ui.settings

import org.jellyfin.androidtv.preference.constant.BitstreamAudioFormat
import org.jellyfin.androidtv.preference.constant.HdrFormat
import org.jellyfin.androidtv.ui.base.badge.CardBadgeCategory
import org.jellyfin.androidtv.ui.base.badge.CardBadgeKind
import org.jellyfin.androidtv.ui.base.clock.ClockPlace
import org.jellyfin.androidtv.ui.navigation.RouteComposable
import org.jellyfin.androidtv.ui.settings.screen.SettingsDeveloperScreen
import org.jellyfin.androidtv.ui.settings.screen.SettingsMainScreen
import org.jellyfin.androidtv.ui.settings.screen.SettingsTelemetryScreen
import org.jellyfin.androidtv.ui.settings.screen.about.SettingsAboutScreen
import org.jellyfin.androidtv.ui.settings.screen.about.SettingsGitHubScreen
import org.jellyfin.androidtv.ui.settings.screen.authentication.SettingsAuthenticationAutoSignInScreen
import org.jellyfin.androidtv.ui.settings.screen.authentication.SettingsAuthenticationScreen
import org.jellyfin.androidtv.ui.settings.screen.authentication.SettingsAuthenticationServerScreen
import org.jellyfin.androidtv.ui.settings.screen.authentication.SettingsAuthenticationServerUserScreen
import org.jellyfin.androidtv.ui.settings.screen.authentication.SettingsAuthenticationSortByScreen
import org.jellyfin.androidtv.ui.settings.screen.backup.SettingsBackupScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.CardBadgeOption
import org.jellyfin.androidtv.ui.settings.screen.customization.DetailRowSize
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsBackdropsScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCoversScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationBackdropAreasScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationBackdropScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationBadgeCategoryScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationBadgeColorScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationBadgeOptionScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationBadgesScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationClockColorScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationClockLookScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationClockScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationCoverSpacingScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationDetailsScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationFocusFrameScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationThemeScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationTimeZoneRegionScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationTimeZoneScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationTrailerPlayerScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsCustomizationUiScaleScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsDetailsButtonsScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsDetailsRowSizeScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.SettingsDetailsRowsScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.subtitle.SettingsSubtitleTextStrokeColorScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.subtitle.SettingsSubtitlesBackgroundColorScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.subtitle.SettingsSubtitlesScreen
import org.jellyfin.androidtv.ui.settings.screen.customization.subtitle.SettingsSubtitlesTextColorScreen
import org.jellyfin.androidtv.ui.settings.screen.home.SettingsHomeLatestCountScreen
import org.jellyfin.androidtv.ui.settings.screen.home.SettingsHomeNextUpCutoffScreen
import org.jellyfin.androidtv.ui.settings.screen.home.SettingsHomeRowCountScreen
import org.jellyfin.androidtv.ui.settings.screen.home.SettingsHomeRowScreen
import org.jellyfin.androidtv.ui.settings.screen.home.SettingsHomeRowsScreen
import org.jellyfin.androidtv.ui.settings.screen.home.SettingsHomeScreen
import org.jellyfin.androidtv.ui.settings.screen.home.SettingsHomeSectionScreen
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesDisplayGridScreen
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesDisplayImageSizeScreen
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesDisplayImageTypeScreen
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesDisplayScreen
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesDisplayTitlesScreen
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesMusicScreen
import org.jellyfin.androidtv.ui.settings.screen.library.SettingsLibrariesScreen
import org.jellyfin.androidtv.ui.settings.screen.license.SettingsLicenseScreen
import org.jellyfin.androidtv.ui.settings.screen.license.SettingsLicensesScreen
import org.jellyfin.androidtv.ui.settings.screen.livetv.SettingsLiveTvGuideChannelOrderScreen
import org.jellyfin.androidtv.ui.settings.screen.livetv.SettingsLiveTvGuideFiltersScreen
import org.jellyfin.androidtv.ui.settings.screen.livetv.SettingsLiveTvGuideOptionsScreen
import org.jellyfin.androidtv.ui.settings.screen.navigation.SettingsNavigationScreen
import org.jellyfin.androidtv.ui.settings.screen.navigation.SettingsStartViewScreen
import org.jellyfin.androidtv.ui.settings.screen.navigation.SettingsToolbarScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.PlayerControlSetting
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackAVCLevelScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackAdvancedScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackAudioBehaviorScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackBitstreamAudioScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackBufferLengthScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackCodecScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackHEVCLevelScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackHdrOverrideScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackHdrOverridesScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackInactivityPromptScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackMaxBitrateScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackPhotoPlayerScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackPlayerScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackRefreshRateSwitchingBehaviorScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackResumeSubtractDurationScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackTranscodeBehaviorScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlaybackZoomModeScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlayerButtonsScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlayerControlScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.SettingsPlayerControlsScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.mediasegment.SettingsPlaybackMediaSegmentScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.mediasegment.SettingsPlaybackMediaSegmentsScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.nextup.SettingsPlaybackNextUpBehaviorScreen
import org.jellyfin.androidtv.ui.settings.screen.playback.nextup.SettingsPlaybackNextUpScreen
import org.jellyfin.androidtv.ui.settings.screen.screensaver.SettingsScreensaverAgeRatingScreen
import org.jellyfin.androidtv.ui.settings.screen.screensaver.SettingsScreensaverScreen
import org.jellyfin.androidtv.ui.settings.screen.screensaver.SettingsScreensaverTimeoutScreen
import org.jellyfin.androidtv.util.TimeZoneRegion
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

object Routes {
	const val MAIN = "/"
	const val AUTHENTICATION = "/authentication"
	const val AUTHENTICATION_FROM_LOGIN = "/authentication+login"
	const val AUTHENTICATION_SERVER = "/authentication/server/{serverId}"
	const val AUTHENTICATION_SERVER_USER = "/authentication/server/{serverId}/user/{userId}"
	const val AUTHENTICATION_SORT_BY = "/authentication/sort-by"
	const val AUTHENTICATION_AUTO_SIGN_IN = "/authentication/auto-sign-in"
	const val CUSTOMIZATION = "/customization"
	const val CUSTOMIZATION_THEME = "/customization/theme"
	const val CUSTOMIZATION_TOOLBAR = "/customization/toolbar"
	const val CUSTOMIZATION_START_VIEW = "/customization/start-view"
	const val CUSTOMIZATION_CLOCK = "/customization/clock"
	const val CUSTOMIZATION_CLOCK_LOOK = "/customization/clock/look/{place}"
	const val CUSTOMIZATION_CLOCK_COLOR = "/customization/clock/color/{place}"
	const val CUSTOMIZATION_TIME_ZONE = "/customization/time-zone"
	const val CUSTOMIZATION_TIME_ZONE_REGION = "/customization/time-zone/{region}"
	const val CUSTOMIZATION_BACKDROP = "/customization/backdrop"
	const val CUSTOMIZATION_UI_SCALE = "/customization/ui-scale"
	const val CUSTOMIZATION_COVER_SPACING = "/customization/cover-spacing"
	const val CUSTOMIZATION_FOCUS_FRAME = "/customization/focus-frame"
	const val CUSTOMIZATION_BADGES = "/customization/badges"
	const val CUSTOMIZATION_BADGES_OPTION = "/customization/badges/option/{option}"
	const val CUSTOMIZATION_BADGES_CATEGORY = "/customization/badges/category/{category}"
	const val CUSTOMIZATION_BADGES_COLOR = "/customization/badges/color/{kind}"
	const val CUSTOMIZATION_BACKDROP_AREAS = "/customization/backdrop-areas"
	const val CUSTOMIZATION_DETAILS = "/customization/details"
	const val CUSTOMIZATION_BACKDROPS = "/customization/backdrops"
	const val CUSTOMIZATION_DETAILS_BUTTONS = "/customization/details/buttons"
	const val CUSTOMIZATION_DETAILS_ROWS = "/customization/details/rows"
	const val CUSTOMIZATION_CAST_SIZE = "/customization/details/cast-size"
	const val CUSTOMIZATION_CHAPTER_SIZE = "/customization/details/chapter-size"
	const val CUSTOMIZATION_SIMILAR_SIZE = "/customization/details/similar-size"
	const val CUSTOMIZATION_TRAILER_PLAYER = "/customization/details/trailer-player"
	const val CUSTOMIZATION_SCREENSAVER = "/customization/screensaver"
	const val CUSTOMIZATION_SCREENSAVER_TIMEOUT = "/customization/screensaver/timeout"
	const val CUSTOMIZATION_SCREENSAVER_AGE_RATING = "/customization/screensaver/age-rating"
	const val CUSTOMIZATION_SUBTITLES = "/customization/subtitles"
	const val CUSTOMIZATION_SUBTITLES_TEXT_COLOR = "/customization/subtitles/text-color"
	const val CUSTOMIZATION_SUBTITLES_BACKGROUND_COLOR = "/customization/subtitles/background-color"
	const val CUSTOMIZATION_SUBTITLES_EDGE_COLOR = "/customization/subtitles/edge-color"
	const val COVERS = "/covers"
	const val NAVIGATION = "/navigation"
	const val LIBRARIES = "/libraries"
	const val LIBRARIES_MUSIC = "/libraries/music/{itemId}"
	const val LIBRARIES_DISPLAY = "/libraries/display/{itemId}/{displayPreferencesId}"
	const val LIBRARIES_DISPLAY_IMAGE_SIZE = "/libraries/display/{itemId}/{displayPreferencesId}/image-size"
	const val LIBRARIES_DISPLAY_IMAGE_TYPE = "/libraries/display/{itemId}/{displayPreferencesId}/image-type"
	const val LIBRARIES_DISPLAY_TITLES = "/libraries/display/{itemId}/{displayPreferencesId}/titles"
	const val LIBRARIES_DISPLAY_GRID = "/libraries/display/{itemId}/{displayPreferencesId}/grid"
	const val HOME = "/home"
	const val HOME_SECTION = "/home/section/{index}"
	const val HOME_ROWS = "/home/rows"
	const val HOME_ROW = "/home/rows/{key}"
	const val HOME_ROW_COUNT = "/home/rows/{key}/count"
	const val HOME_LATEST_COUNT = "/home/latest-count"
	const val HOME_NEXT_UP_CUTOFF = "/home/next-up-cutoff"
	const val LIVETV_GUIDE_FILTERS = "/livetv/guide/filters"
	const val LIVETV_GUIDE_OPTIONS = "/livetv/guide/options"
	const val LIVETV_GUIDE_CHANNEL_ORDER = "/livetv/guide/channel-order"
	const val PLAYBACK = "/playback"
	const val PLAYBACK_PLAYER = "/playback/player"
	const val PLAYBACK_CONTROLS = "/playback/controls"
	const val PLAYBACK_CONTROL = "/playback/controls/choice/{setting}"
	const val PLAYBACK_CONTROL_BUTTONS = "/playback/controls/buttons"
	const val PLAYBACK_PHOTO_PLAYER = "/playback/photo-player"
	const val PLAYBACK_NEXT_UP = "/playback/next-up"
	const val PLAYBACK_NEXT_UP_BEHAVIOR = "/playback/next-up/behavior"
	const val PLAYBACK_INACTIVITY_PROMPT = "/playback/inactivity-prompt"
	const val PLAYBACK_MEDIA_SEGMENTS = "/playback/media-segments"
	const val PLAYBACK_MEDIA_SEGMENT = "/playback/media-segments/{segmentType}"
	const val PLAYBACK_ADVANCED = "/playback/advanced"
	const val PLAYBACK_RESUME_SUBTRACT_DURATION = "/playback/resume-subtract-duration"
	const val PLAYBACK_MAX_BITRATE = "/playback/max-bitrate"
	const val PLAYBACK_REFRESH_RATE_SWITCHING_BEHAVIOR = "/playback/refresh-rate-switching-behavior"
	const val PLAYBACK_TRANSCODE_BEHAVIOR = "/playback/transcode-behavior"
	const val PLAYBACK_ZOOM_MODE = "/playback/zoom-mode"
	const val PLAYBACK_BUFFER_LENGTH = "/playback/buffer-length"
	const val PLAYBACK_HDR_OVERRIDES = "/playback/hdr-overrides"
	const val PLAYBACK_HDR_OVERRIDE = "/playback/hdr-overrides/{format}"
	const val PLAYBACK_AUDIO_BEHAVIOR = "/playback/audio-behavior"
	const val PLAYBACK_CODEC = "/playback/codec"
	const val PLAYBACK_BITSTREAM_AUDIO = "/playback/codec/bitstream-audio/{format}"
	const val PLAYBACK_AVC_LEVEL = "/playback/codec/avc-level"
	const val PLAYBACK_HEVC_LEVEL = "/playback/codec/hevc-level"
	const val TELEMETRY = "/telemetry"
	const val DEVELOPER = "/developer"
	const val BACKUP = "/backup"
	const val ABOUT = "/about"
	const val GITHUB = "/github"
	const val LICENSES = "/licenses"
	const val LICENSE = "/license/{artifactId}"
}

val routes = mapOf<String, RouteComposable>(
	Routes.MAIN to {
		SettingsMainScreen()
	},
	Routes.AUTHENTICATION to {
		SettingsAuthenticationScreen(false)
	},
	Routes.AUTHENTICATION_FROM_LOGIN to {
		SettingsAuthenticationScreen(true)
	},
	Routes.AUTHENTICATION_SERVER to { context ->
		SettingsAuthenticationServerScreen(
			serverId = context.parameters["serverId"]?.toUUIDOrNull()!!
		)
	},
	Routes.AUTHENTICATION_SERVER_USER to { context ->
		SettingsAuthenticationServerUserScreen(
			serverId = context.parameters["serverId"]?.toUUIDOrNull()!!,
			userId = context.parameters["userId"]?.toUUIDOrNull()!!
		)
	},
	Routes.AUTHENTICATION_SORT_BY to {
		SettingsAuthenticationSortByScreen()
	},
	Routes.AUTHENTICATION_AUTO_SIGN_IN to {
		SettingsAuthenticationAutoSignInScreen()
	},
	Routes.CUSTOMIZATION to {
		SettingsCustomizationScreen()
	},
	Routes.CUSTOMIZATION_THEME to {
		SettingsCustomizationThemeScreen()
	},
	Routes.NAVIGATION to {
		SettingsNavigationScreen()
	},
	Routes.CUSTOMIZATION_TOOLBAR to {
		SettingsToolbarScreen()
	},
	Routes.CUSTOMIZATION_START_VIEW to {
		SettingsStartViewScreen()
	},
	Routes.CUSTOMIZATION_CLOCK to {
		SettingsCustomizationClockScreen()
	},
	Routes.CUSTOMIZATION_CLOCK_LOOK to { context ->
		SettingsCustomizationClockLookScreen(ClockPlace.valueOf(context.parameters["place"]!!))
	},
	Routes.CUSTOMIZATION_CLOCK_COLOR to { context ->
		SettingsCustomizationClockColorScreen(ClockPlace.valueOf(context.parameters["place"]!!))
	},
	Routes.CUSTOMIZATION_TIME_ZONE to {
		SettingsCustomizationTimeZoneScreen()
	},
	Routes.CUSTOMIZATION_TIME_ZONE_REGION to { context ->
		SettingsCustomizationTimeZoneRegionScreen(TimeZoneRegion.valueOf(context.parameters["region"]!!))
	},
	Routes.CUSTOMIZATION_BACKDROP to {
		SettingsCustomizationBackdropScreen()
	},
	Routes.CUSTOMIZATION_UI_SCALE to {
		SettingsCustomizationUiScaleScreen()
	},
	Routes.COVERS to {
		SettingsCoversScreen()
	},
	Routes.CUSTOMIZATION_COVER_SPACING to {
		SettingsCustomizationCoverSpacingScreen()
	},
	Routes.CUSTOMIZATION_FOCUS_FRAME to {
		SettingsCustomizationFocusFrameScreen()
	},
	Routes.CUSTOMIZATION_BADGES to {
		SettingsCustomizationBadgesScreen()
	},
	Routes.CUSTOMIZATION_BADGES_OPTION to { context ->
		SettingsCustomizationBadgeOptionScreen(CardBadgeOption.entries.first { it.route == context.parameters["option"] })
	},
	Routes.CUSTOMIZATION_BADGES_CATEGORY to { context ->
		SettingsCustomizationBadgeCategoryScreen(CardBadgeCategory.entries.first { it.key == context.parameters["category"] })
	},
	Routes.CUSTOMIZATION_BADGES_COLOR to { context ->
		SettingsCustomizationBadgeColorScreen(CardBadgeKind.valueOf(context.parameters["kind"]!!))
	},
	Routes.CUSTOMIZATION_BACKDROP_AREAS to {
		SettingsCustomizationBackdropAreasScreen()
	},
	Routes.CUSTOMIZATION_DETAILS to {
		SettingsCustomizationDetailsScreen()
	},
	Routes.CUSTOMIZATION_BACKDROPS to {
		SettingsBackdropsScreen()
	},
	Routes.CUSTOMIZATION_DETAILS_BUTTONS to {
		SettingsDetailsButtonsScreen()
	},
	Routes.CUSTOMIZATION_DETAILS_ROWS to {
		SettingsDetailsRowsScreen()
	},
	Routes.CUSTOMIZATION_CAST_SIZE to {
		SettingsDetailsRowSizeScreen(DetailRowSize.CAST)
	},
	Routes.CUSTOMIZATION_CHAPTER_SIZE to {
		SettingsDetailsRowSizeScreen(DetailRowSize.CHAPTERS)
	},
	Routes.CUSTOMIZATION_SIMILAR_SIZE to {
		SettingsDetailsRowSizeScreen(DetailRowSize.SIMILAR)
	},
	Routes.CUSTOMIZATION_TRAILER_PLAYER to {
		SettingsCustomizationTrailerPlayerScreen()
	},
	Routes.CUSTOMIZATION_SCREENSAVER to {
		SettingsScreensaverScreen()
	},
	Routes.CUSTOMIZATION_SCREENSAVER_TIMEOUT to {
		SettingsScreensaverTimeoutScreen()
	},
	Routes.CUSTOMIZATION_SCREENSAVER_AGE_RATING to {
		SettingsScreensaverAgeRatingScreen()
	},
	Routes.CUSTOMIZATION_SUBTITLES to {
		SettingsSubtitlesScreen()
	},
	Routes.CUSTOMIZATION_SUBTITLES_TEXT_COLOR to {
		SettingsSubtitlesTextColorScreen()
	},
	Routes.CUSTOMIZATION_SUBTITLES_BACKGROUND_COLOR to {
		SettingsSubtitlesBackgroundColorScreen()
	},
	Routes.CUSTOMIZATION_SUBTITLES_EDGE_COLOR to {
		SettingsSubtitleTextStrokeColorScreen()
	},
	Routes.LIBRARIES to {
		SettingsLibrariesScreen()
	},
	Routes.LIBRARIES_MUSIC to { context ->
		SettingsLibrariesMusicScreen(context.parameters["itemId"]?.toUUIDOrNull()!!)
	},
	Routes.LIBRARIES_DISPLAY to { context ->
		SettingsLibrariesDisplayScreen(context.parameters["itemId"]?.toUUIDOrNull()!!, context.parameters["displayPreferencesId"]!!)
	},
	Routes.LIBRARIES_DISPLAY_IMAGE_SIZE to { context ->
		SettingsLibrariesDisplayImageSizeScreen(
			context.parameters["itemId"]?.toUUIDOrNull()!!,
			context.parameters["displayPreferencesId"]!!
		)
	},
	Routes.LIBRARIES_DISPLAY_IMAGE_TYPE to { context ->
		SettingsLibrariesDisplayImageTypeScreen(
			context.parameters["itemId"]?.toUUIDOrNull()!!,
			context.parameters["displayPreferencesId"]!!
		)
	},
	Routes.LIBRARIES_DISPLAY_TITLES to { context ->
		SettingsLibrariesDisplayTitlesScreen(context.parameters["itemId"]?.toUUIDOrNull()!!, context.parameters["displayPreferencesId"]!!)
	},
	Routes.LIBRARIES_DISPLAY_GRID to { context ->
		SettingsLibrariesDisplayGridScreen(context.parameters["itemId"]?.toUUIDOrNull()!!, context.parameters["displayPreferencesId"]!!)
	},
	Routes.HOME to {
		SettingsHomeScreen()
	},
	Routes.HOME_SECTION to { context ->
		SettingsHomeSectionScreen(context.parameters["index"]?.toInt()!!)
	},
	Routes.HOME_ROWS to {
		SettingsHomeRowsScreen()
	},
	Routes.HOME_ROW to { context ->
		SettingsHomeRowScreen(context.parameters["key"]!!)
	},
	Routes.HOME_ROW_COUNT to { context ->
		SettingsHomeRowCountScreen(context.parameters["key"]!!)
	},
	Routes.HOME_LATEST_COUNT to {
		SettingsHomeLatestCountScreen()
	},
	Routes.HOME_NEXT_UP_CUTOFF to {
		SettingsHomeNextUpCutoffScreen()
	},
	Routes.LIVETV_GUIDE_FILTERS to {
		SettingsLiveTvGuideFiltersScreen()
	},
	Routes.LIVETV_GUIDE_OPTIONS to {
		SettingsLiveTvGuideOptionsScreen()
	},
	Routes.LIVETV_GUIDE_CHANNEL_ORDER to {
		SettingsLiveTvGuideChannelOrderScreen()
	},
	Routes.PLAYBACK to {
		SettingsPlaybackScreen()
	},
	Routes.PLAYBACK_PLAYER to {
		SettingsPlaybackPlayerScreen()
	},
	Routes.PLAYBACK_CONTROLS to {
		SettingsPlayerControlsScreen()
	},
	Routes.PLAYBACK_CONTROL to { context ->
		SettingsPlayerControlScreen(
			setting = PlayerControlSetting.entries.first { it.key == context.parameters["setting"] },
		)
	},
	Routes.PLAYBACK_CONTROL_BUTTONS to {
		SettingsPlayerButtonsScreen()
	},
	Routes.PLAYBACK_PHOTO_PLAYER to {
		SettingsPlaybackPhotoPlayerScreen()
	},
	Routes.PLAYBACK_NEXT_UP to {
		SettingsPlaybackNextUpScreen()
	},
	Routes.PLAYBACK_NEXT_UP_BEHAVIOR to {
		SettingsPlaybackNextUpBehaviorScreen()
	},
	Routes.PLAYBACK_INACTIVITY_PROMPT to {
		SettingsPlaybackInactivityPromptScreen()
	},
	Routes.PLAYBACK_MEDIA_SEGMENTS to {
		SettingsPlaybackMediaSegmentsScreen()
	},
	Routes.PLAYBACK_MEDIA_SEGMENT to { context ->
		SettingsPlaybackMediaSegmentScreen(
			segmentType = context.parameters["segmentType"]?.let(MediaSegmentType::fromNameOrNull)!!,
		)
	},
	Routes.PLAYBACK_ADVANCED to {
		SettingsPlaybackAdvancedScreen()
	},
	Routes.PLAYBACK_RESUME_SUBTRACT_DURATION to {
		SettingsPlaybackResumeSubtractDurationScreen()
	},
	Routes.PLAYBACK_MAX_BITRATE to {
		SettingsPlaybackMaxBitrateScreen()
	},
	Routes.PLAYBACK_REFRESH_RATE_SWITCHING_BEHAVIOR to {
		SettingsPlaybackRefreshRateSwitchingBehaviorScreen()
	},
	Routes.PLAYBACK_TRANSCODE_BEHAVIOR to {
		SettingsPlaybackTranscodeBehaviorScreen()
	},
	Routes.PLAYBACK_ZOOM_MODE to {
		SettingsPlaybackZoomModeScreen()
	},
	Routes.PLAYBACK_BUFFER_LENGTH to {
		SettingsPlaybackBufferLengthScreen()
	},
	Routes.PLAYBACK_HDR_OVERRIDES to {
		SettingsPlaybackHdrOverridesScreen()
	},
	Routes.PLAYBACK_HDR_OVERRIDE to { context ->
		SettingsPlaybackHdrOverrideScreen(
			format = context.parameters["format"]?.let(HdrFormat::valueOf)!!,
		)
	},
	Routes.PLAYBACK_AUDIO_BEHAVIOR to {
		SettingsPlaybackAudioBehaviorScreen()
	},
	Routes.PLAYBACK_CODEC to {
		SettingsPlaybackCodecScreen()
	},
	Routes.PLAYBACK_BITSTREAM_AUDIO to { context ->
		SettingsPlaybackBitstreamAudioScreen(
			format = context.parameters["format"]?.let(BitstreamAudioFormat::valueOf)!!,
		)
	},
	Routes.PLAYBACK_AVC_LEVEL to {
		SettingsPlaybackAVCLevelScreen()
	},
	Routes.PLAYBACK_HEVC_LEVEL to {
		SettingsPlaybackHEVCLevelScreen()
	},
	Routes.TELEMETRY to {
		SettingsTelemetryScreen()
	},
	Routes.DEVELOPER to {
		SettingsDeveloperScreen()
	},
	Routes.BACKUP to {
		SettingsBackupScreen()
	},
	Routes.GITHUB to {
		SettingsGitHubScreen()
	},
	Routes.ABOUT to { context ->
		SettingsAboutScreen(context.parameters["fromLogin"] == "true")
	},
	Routes.LICENSES to {
		SettingsLicensesScreen()
	},
	Routes.LICENSE to { context ->
		SettingsLicenseScreen(
			artifactId = context.parameters["artifactId"]!!
		)
	},
)
