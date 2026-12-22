package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath
import org.jellyfin.androidtv.ui.playback.rewrite.newPlayerNightMode
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.ui.playback.segment.toMediaSegmentActions
import org.jellyfin.androidtv.ui.playback.segment.toMediaSegmentActionsString
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAction as PlayerMediaSegmentAction

private fun entry(kind: BaseItemKind, mediaType: MediaType, options: StreamOptions? = null) = QueueEntry().apply {
	baseItem = BaseItemDto(id = UUID.randomUUID(), type = kind, mediaType = mediaType)
	streamOptions = options
}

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
		isMusicPath(entry(BaseItemKind.AUDIO, MediaType.AUDIO)) shouldBe true
		isMusicPath(entry(BaseItemKind.AUDIO, MediaType.AUDIO, StreamOptions())) shouldBe true
	}

	test("a video the music path queued stays on it, also with the new video player switched on") {
		// PlaybackLauncher sends the whole list to the music screen once one item is audio, whatever the switch says; it has no ask
		// to skip, and before the rewrite such a video skipped intros
		val defaults = FakeRepository(UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions())

		for (kind in listOf(BaseItemKind.MUSIC_VIDEO, BaseItemKind.VIDEO, BaseItemKind.EPISODE)) {
			val queued = entry(kind, MediaType.VIDEO)
			isMusicPath(queued) shouldBe true
			defaults.getPlayerSegmentActions(isMusicPath(queued)) shouldBe mapOf(MediaSegmentType.INTRO to PlayerMediaSegmentAction.SKIP)
		}
		isMusicPath(null) shouldBe true
	}

	test("a video the video player screen queued follows the preferences") {
		val defaults = FakeRepository(UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions())

		for (kind in listOf(BaseItemKind.MUSIC_VIDEO, BaseItemKind.EPISODE, BaseItemKind.MOVIE)) {
			val queued = entry(kind, MediaType.VIDEO, StreamOptions())
			isMusicPath(queued) shouldBe false
			defaults.getPlayerSegmentActions(isMusicPath(queued))[MediaSegmentType.INTRO] shouldBe PlayerMediaSegmentAction.ASK_TO_SKIP
		}
	}

	test("night mode in the new player only with the new video player switched on") {
		// Switched off, the new player only plays the music path, where a video from a mixed list never had night mode
		newPlayerNightMode(nightModeEnabled = true, newVideoPlayerEnabled = false) shouldBe false
		newPlayerNightMode(nightModeEnabled = true, newVideoPlayerEnabled = true) shouldBe true
		newPlayerNightMode(nightModeEnabled = false, newVideoPlayerEnabled = true) shouldBe false
		newPlayerNightMode(nightModeEnabled = false, newVideoPlayerEnabled = false) shouldBe false
	}
})
