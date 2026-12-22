package org.jellyfin.playback.jellyfin.mediasegment

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class MediaSegmentDecisionTests : FunSpec({
	fun decide(action: MediaSegmentAction?, duration: Duration, type: MediaSegmentType = MediaSegmentType.INTRO) =
		MediaSegmentDecision.decide(type, duration, action)

	fun segment(type: MediaSegmentType, start: Duration, end: Duration) = MediaSegmentDto(
		id = UUID.randomUUID(),
		itemId = UUID.randomUUID(),
		type = type,
		startTicks = start.inWholeTicks,
		endTicks = end.inWholeTicks,
	)

	test("skip needs at least one second") {
		decide(MediaSegmentAction.SKIP, 999.milliseconds) shouldBe MediaSegmentAction.NOTHING
		decide(MediaSegmentAction.SKIP, 1.seconds) shouldBe MediaSegmentAction.SKIP
		decide(MediaSegmentAction.SKIP, 90.seconds) shouldBe MediaSegmentAction.SKIP
	}

	test("ask to skip needs at least three seconds") {
		decide(MediaSegmentAction.ASK_TO_SKIP, 2999.milliseconds) shouldBe MediaSegmentAction.NOTHING
		decide(MediaSegmentAction.ASK_TO_SKIP, 3.seconds) shouldBe MediaSegmentAction.ASK_TO_SKIP
		decide(MediaSegmentAction.ASK_TO_SKIP, 90.seconds) shouldBe MediaSegmentAction.ASK_TO_SKIP
	}

	test("nothing and no chosen action never act") {
		decide(MediaSegmentAction.NOTHING, 90.seconds) shouldBe MediaSegmentAction.NOTHING
		decide(null, 90.seconds) shouldBe MediaSegmentAction.NOTHING
	}

	test("an unknown type never acts") {
		decide(MediaSegmentAction.SKIP, 90.seconds, MediaSegmentType.UNKNOWN) shouldBe MediaSegmentAction.NOTHING
		decide(MediaSegmentAction.ASK_TO_SKIP, 90.seconds, MediaSegmentType.UNKNOWN) shouldBe MediaSegmentAction.NOTHING
	}

	test("each type uses its own action") {
		val actions = mapOf(
			MediaSegmentType.INTRO to MediaSegmentAction.ASK_TO_SKIP,
			MediaSegmentType.OUTRO to MediaSegmentAction.SKIP,
			MediaSegmentType.RECAP to MediaSegmentAction.NOTHING,
		)

		MediaSegmentDecision.decide(segment(MediaSegmentType.INTRO, 10.seconds, 70.seconds), actions) shouldBe
			MediaSegmentAction.ASK_TO_SKIP
		MediaSegmentDecision.decide(segment(MediaSegmentType.OUTRO, 10.seconds, 70.seconds), actions) shouldBe MediaSegmentAction.SKIP
		MediaSegmentDecision.decide(segment(MediaSegmentType.RECAP, 10.seconds, 70.seconds), actions) shouldBe MediaSegmentAction.NOTHING
		MediaSegmentDecision.decide(segment(MediaSegmentType.PREVIEW, 10.seconds, 70.seconds), actions) shouldBe
			MediaSegmentAction.NOTHING
	}

	test("the segment duration is measured from start to end") {
		val actions = mapOf(MediaSegmentType.INTRO to MediaSegmentAction.ASK_TO_SKIP)

		MediaSegmentDecision.decide(segment(MediaSegmentType.INTRO, 60.seconds, 62.seconds), actions) shouldBe MediaSegmentAction.NOTHING
		MediaSegmentDecision.decide(segment(MediaSegmentType.INTRO, 60.seconds, 63.seconds), actions) shouldBe
			MediaSegmentAction.ASK_TO_SKIP
	}

	test("an item change withdraws the offer that is still showing") {
		val tracker = MediaSegmentAskTracker()
		val outro = segment(MediaSegmentType.OUTRO, 40.minutes, 42.minutes)

		tracker.show(outro) shouldBe MediaSegmentAskEvent.Show(outro)
		tracker.withdraw() shouldBe MediaSegmentAskEvent.Hide(outro)
		tracker.withdraw() shouldBe null
	}

	test("an item change withdraws nothing after the segment was left") {
		val tracker = MediaSegmentAskTracker()
		val intro = segment(MediaSegmentType.INTRO, 10.seconds, 70.seconds)

		tracker.withdraw() shouldBe null
		tracker.show(intro)
		tracker.hide(intro) shouldBe MediaSegmentAskEvent.Hide(intro)
		tracker.withdraw() shouldBe null
	}

	test("leaving an older segment keeps the offer of the newer one") {
		val tracker = MediaSegmentAskTracker()
		val intro = segment(MediaSegmentType.INTRO, 10.seconds, 70.seconds)
		val recap = segment(MediaSegmentType.RECAP, 60.seconds, 90.seconds)

		tracker.show(intro)
		tracker.show(recap)
		tracker.hide(intro)
		tracker.withdraw() shouldBe MediaSegmentAskEvent.Hide(recap)
	}

	test("the end of playback withdraws the offer that is still showing") {
		val tracker = MediaSegmentAskTracker()
		val outro = segment(MediaSegmentType.OUTRO, 40.minutes, 42.minutes)
		val events = mutableListOf<MediaSegmentAskEvent.Hide>()
		val entries = flow {
			emit("episode 1")
			tracker.show(outro)
			emit(null)
		}

		entries.withdrawOfferOnChange(tracker, events::add).toList() shouldBe listOf("episode 1")
		events shouldBe listOf(MediaSegmentAskEvent.Hide(outro))
		tracker.withdraw() shouldBe null
	}

	test("the next item after the end of playback withdraws nothing again") {
		val tracker = MediaSegmentAskTracker()
		val outro = segment(MediaSegmentType.OUTRO, 40.minutes, 42.minutes)
		val events = mutableListOf<MediaSegmentAskEvent.Hide>()
		val entries = flow {
			tracker.show(outro)
			emit(null)
			emit("episode 2")
		}

		entries.withdrawOfferOnChange(tracker, events::add).toList() shouldBe listOf("episode 2")
		events shouldBe listOf(MediaSegmentAskEvent.Hide(outro))
	}

	test("a segment is only skipped while its own item plays") {
		val outro = segment(MediaSegmentType.OUTRO, 40.minutes, 42.minutes)

		MediaSegmentAskTracker.belongsTo(outro, outro.itemId) shouldBe true
		MediaSegmentAskTracker.belongsTo(outro, UUID.randomUUID()) shouldBe false
		MediaSegmentAskTracker.belongsTo(outro, null) shouldBe false
	}
})
