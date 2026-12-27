package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath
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

	test("by default the intro asks and the outro is skipped") {
		UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions() shouldBe mapOf(
			MediaSegmentType.INTRO to MediaSegmentAction.ASK_TO_SKIP,
			MediaSegmentType.OUTRO to MediaSegmentAction.SKIP,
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
			MediaSegmentType.OUTRO to PlayerMediaSegmentAction.SKIP,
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
			FakeRepository(actions).getPlayerSegmentActions(musicPath = true, inARow = false) shouldBe
				mapOf(MediaSegmentType.INTRO to PlayerMediaSegmentAction.SKIP)
		}
	}

	test("off the music path the preferences apply") {
		val repository = FakeRepository(mapOf(MediaSegmentType.OUTRO to MediaSegmentAction.SKIP))

		repository.getPlayerSegmentActions(musicPath = false, inARow = false) shouldBe repository.getPlayerSegmentActions()
		repository.getPlayerSegmentActions(musicPath = false, inARow = false)[MediaSegmentType.OUTRO] shouldBe PlayerMediaSegmentAction.SKIP
	}

	test("in a row only the first episode asks") {
		val repository = FakeRepository(mapOf(MediaSegmentType.INTRO to MediaSegmentAction.SKIP_IN_A_ROW))

		repository.getPlayerSegmentActions(musicPath = false, inARow = false)[MediaSegmentType.INTRO] shouldBe PlayerMediaSegmentAction.ASK_TO_SKIP
		repository.getPlayerSegmentActions(musicPath = false, inARow = true)[MediaSegmentType.INTRO] shouldBe PlayerMediaSegmentAction.SKIP
	}

	test("only intros and recaps can be skipped in a row") {
		MediaSegmentRepository.SupportedTypes.filter { MediaSegmentAction.SKIP_IN_A_ROW in MediaSegmentRepository.actionsFor(it) } shouldBe
			listOf(MediaSegmentType.INTRO, MediaSegmentType.RECAP)
		MediaSegmentRepository.actionsFor(MediaSegmentType.OUTRO).size shouldBe 3
	}

	test("music is always on the music path") {
		isMusicPath(entry(BaseItemKind.AUDIO, MediaType.AUDIO)) shouldBe true
		isMusicPath(entry(BaseItemKind.AUDIO, MediaType.AUDIO, StreamOptions())) shouldBe true
	}

	test("a video the music path queued stays on it") {
		// PlaybackLauncher sends the whole list to the music screen once one item is audio; it has no
		// ask to skip
		val defaults = FakeRepository(UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions())

		for (kind in listOf(BaseItemKind.MUSIC_VIDEO, BaseItemKind.VIDEO, BaseItemKind.EPISODE)) {
			val queued = entry(kind, MediaType.VIDEO)
			isMusicPath(queued) shouldBe true
			defaults.getPlayerSegmentActions(isMusicPath(queued), inARow = false) shouldBe mapOf(MediaSegmentType.INTRO to PlayerMediaSegmentAction.SKIP)
		}
		isMusicPath(null) shouldBe true
	}

	test("a video the video player screen queued follows the preferences") {
		val defaults = FakeRepository(UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions())

		for (kind in listOf(BaseItemKind.MUSIC_VIDEO, BaseItemKind.EPISODE, BaseItemKind.MOVIE)) {
			val queued = entry(kind, MediaType.VIDEO, StreamOptions())
			isMusicPath(queued) shouldBe false
			defaults.getPlayerSegmentActions(isMusicPath(queued), inARow = false)[MediaSegmentType.INTRO] shouldBe PlayerMediaSegmentAction.ASK_TO_SKIP
		}
	}
})
