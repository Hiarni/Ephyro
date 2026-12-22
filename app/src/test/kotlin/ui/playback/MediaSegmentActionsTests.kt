package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath
import org.jellyfin.androidtv.ui.playback.rewrite.musicPathRule
import org.jellyfin.androidtv.ui.playback.rewrite.newPlayerNightMode
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.playback.segment.toMediaSegmentActions
import org.jellyfin.androidtv.ui.playback.segment.toMediaSegmentActionsString
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAction as PlayerMediaSegmentAction

class MediaSegmentActionsTests : FunSpec({
	class FakeRepository(private val actions: Map<MediaSegmentType, MediaSegmentAction>) : MediaSegmentRepository {
		override fun getDefaultSegmentTypeAction(type: MediaSegmentType) =
			if (type in MediaSegmentRepository.SupportedTypes) actions[type] ?: MediaSegmentAction.NOTHING else MediaSegmentAction.NOTHING

		override fun setDefaultSegmentTypeAction(type: MediaSegmentType, action: MediaSegmentAction) = Unit
		override suspend fun getSegmentsForItem(item: BaseItemDto): List<MediaSegmentDto> = emptyList()
		override fun getMediaSegmentAction(segment: MediaSegmentDto) = getDefaultSegmentTypeAction(segment.type)
	}

	test("the preference string reads back to the same actions") {
		val actions = mapOf(
			MediaSegmentType.INTRO to MediaSegmentAction.SKIP,
			MediaSegmentType.OUTRO to MediaSegmentAction.ASK_TO_SKIP,
			MediaSegmentType.PREVIEW to MediaSegmentAction.NOTHING,
			MediaSegmentType.RECAP to MediaSegmentAction.SKIP,
			MediaSegmentType.COMMERCIAL to MediaSegmentAction.ASK_TO_SKIP,
		)

		actions.toMediaSegmentActionsString().toMediaSegmentActions() shouldBe actions
	}

	test("by default intro and outro ask to skip") {
		UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions() shouldBe mapOf(
			MediaSegmentType.INTRO to MediaSegmentAction.ASK_TO_SKIP,
			MediaSegmentType.OUTRO to MediaSegmentAction.ASK_TO_SKIP,
		)
	}

	test("malformed entries are skipped") {
		"".toMediaSegmentActions().shouldBeEmpty()
		"Intro=SKIP,Outro,Recap=JUMP,=SKIP,Outro=ASK_TO_SKIP".toMediaSegmentActions() shouldBe mapOf(
			MediaSegmentType.INTRO to MediaSegmentAction.SKIP,
			MediaSegmentType.OUTRO to MediaSegmentAction.ASK_TO_SKIP,
		)
	}

	test("the new player gets an action for every supported type") {
		val defaults = UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions()

		FakeRepository(defaults).getPlayerSegmentActions() shouldBe mapOf(
			MediaSegmentType.INTRO to PlayerMediaSegmentAction.ASK_TO_SKIP,
			MediaSegmentType.OUTRO to PlayerMediaSegmentAction.ASK_TO_SKIP,
			MediaSegmentType.PREVIEW to PlayerMediaSegmentAction.NOTHING,
			MediaSegmentType.RECAP to PlayerMediaSegmentAction.NOTHING,
			MediaSegmentType.COMMERCIAL to PlayerMediaSegmentAction.NOTHING,
		)

		FakeRepository(mapOf(MediaSegmentType.RECAP to MediaSegmentAction.SKIP)).getPlayerSegmentActions()[MediaSegmentType.RECAP] shouldBe
			PlayerMediaSegmentAction.SKIP
	}

	test("the music path only skips intros, whatever the preferences say") {
		val preferences = listOf(
			UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions(),
			MediaSegmentRepository.SupportedTypes.associateWith { MediaSegmentAction.NOTHING },
			MediaSegmentRepository.SupportedTypes.associateWith { MediaSegmentAction.SKIP },
		)

		for (actions in preferences) {
			FakeRepository(actions).getPlayerSegmentActions(musicPath = true) shouldBe
				mapOf(MediaSegmentType.INTRO to PlayerMediaSegmentAction.SKIP)
		}
	}

	test("off the music path the preferences apply") {
		val repository = FakeRepository(mapOf(MediaSegmentType.OUTRO to MediaSegmentAction.SKIP))

		repository.getPlayerSegmentActions(musicPath = false) shouldBe repository.getPlayerSegmentActions()
		repository.getPlayerSegmentActions(musicPath = false)[MediaSegmentType.OUTRO] shouldBe PlayerMediaSegmentAction.SKIP
	}

	test("music is always on the music path") {
		val track = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.AUDIO, mediaType = MediaType.AUDIO)

		isMusicPath(track, newVideoPlayerEnabled = true) shouldBe true
		isMusicPath(track, newVideoPlayerEnabled = false) shouldBe true
	}

	test("with the new video player switched off a video from a mixed music list stays on the music path") {
		// PlaybackLauncher sends the whole list to the music path once one item is audio; before the rewrite such a video skipped intros
		val clip = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_VIDEO, mediaType = MediaType.VIDEO)
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, mediaType = MediaType.VIDEO)

		isMusicPath(clip, newVideoPlayerEnabled = false) shouldBe true
		isMusicPath(episode, newVideoPlayerEnabled = false) shouldBe true
		isMusicPath(null, newVideoPlayerEnabled = false) shouldBe true
	}

	test("the rule reads the switch for the new video player again for each item") {
		val clip = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_VIDEO, mediaType = MediaType.VIDEO)
		var enabled = false
		val preferences = mockk<UserPreferences>().also { every { it[UserPreferences.playbackRewriteVideoEnabled] } answers { enabled } }
		val rule = preferences.musicPathRule()

		rule(clip) shouldBe true
		enabled = true
		rule(clip) shouldBe false
	}

	test("with the new video player switched on videos follow the preferences") {
		val clip = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_VIDEO, mediaType = MediaType.VIDEO)
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, mediaType = MediaType.VIDEO)

		isMusicPath(clip, newVideoPlayerEnabled = true) shouldBe false
		isMusicPath(episode, newVideoPlayerEnabled = true) shouldBe false
		isMusicPath(null, newVideoPlayerEnabled = true) shouldBe false
	}

	test("night mode in the new player only with the new video player switched on") {
		// Switched off, the new player only plays the music path, where a video from a mixed list never had night mode
		newPlayerNightMode(nightModeEnabled = true, newVideoPlayerEnabled = false) shouldBe false
		newPlayerNightMode(nightModeEnabled = true, newVideoPlayerEnabled = true) shouldBe true
		newPlayerNightMode(nightModeEnabled = false, newVideoPlayerEnabled = true) shouldBe false
		newPlayerNightMode(nightModeEnabled = false, newVideoPlayerEnabled = false) shouldBe false
	}
})
