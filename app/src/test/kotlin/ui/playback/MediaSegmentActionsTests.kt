package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.UserPreferences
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

	test("music only skips intros, whatever the preferences say") {
		val track = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.AUDIO, mediaType = MediaType.AUDIO)
		val preferences = listOf(
			UserPreferences.mediaSegmentActions.defaultValue.toMediaSegmentActions(),
			MediaSegmentRepository.SupportedTypes.associateWith { MediaSegmentAction.NOTHING },
			MediaSegmentRepository.SupportedTypes.associateWith { MediaSegmentAction.SKIP },
		)

		for (actions in preferences) {
			FakeRepository(actions).getPlayerSegmentActions(track) shouldBe mapOf(MediaSegmentType.INTRO to PlayerMediaSegmentAction.SKIP)
		}
	}

	test("videos and items without a base item follow the preferences") {
		val repository = FakeRepository(mapOf(MediaSegmentType.OUTRO to MediaSegmentAction.SKIP))
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, mediaType = MediaType.VIDEO)

		repository.getPlayerSegmentActions(episode) shouldBe repository.getPlayerSegmentActions()
		repository.getPlayerSegmentActions(null) shouldBe repository.getPlayerSegmentActions()
		repository.getPlayerSegmentActions(episode)[MediaSegmentType.OUTRO] shouldBe PlayerMediaSegmentAction.SKIP
	}
})
