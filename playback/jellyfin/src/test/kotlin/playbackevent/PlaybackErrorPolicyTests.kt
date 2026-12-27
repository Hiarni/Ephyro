package org.jellyfin.playback.jellyfin.playbackevent

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.playback.jellyfin.mediastream.PlaybackInfoException
import org.jellyfin.sdk.model.api.PlaybackErrorCode
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

private val withoutDirectPlay = PlaybackErrorDecision.Retry(enableDirectPlay = false, enableDirectStream = true, allowStreamCopy = true)
private val withoutDirectStream = PlaybackErrorDecision.Retry(enableDirectPlay = false, enableDirectStream = false, allowStreamCopy = false)

class PlaybackErrorPolicyTests : FunSpec({
	test("first without direct play, then without direct stream, then it gives up") {
		val time = TestTimeSource()
		val policy = PlaybackErrorPolicy(time)
		val entry = Any()

		policy.onError(entry, liveDirect = false) shouldBe withoutDirectPlay
		time += 5.seconds
		policy.onError(entry, liveDirect = false) shouldBe withoutDirectStream
		time += 30.seconds
		policy.onError(entry, liveDirect = false) shouldBe PlaybackErrorDecision.GiveUp
	}

	test("more than 30 seconds since the last error start the count over, exactly 30 do not") {
		val time = TestTimeSource()
		val policy = PlaybackErrorPolicy(time)
		val entry = Any()

		policy.onError(entry, liveDirect = false) shouldBe withoutDirectPlay
		time += 30.seconds
		policy.onError(entry, liveDirect = false) shouldBe withoutDirectStream
		time += 30.seconds + 1.milliseconds
		policy.onError(entry, liveDirect = false) shouldBe withoutDirectPlay
	}

	test("another entry starts over") {
		val policy = PlaybackErrorPolicy(TestTimeSource())
		val first = Any()

		policy.onError(first, liveDirect = false)
		policy.onError(first, liveDirect = false)
		policy.onError(Any(), liveDirect = false) shouldBe withoutDirectPlay
	}

	test("live TV played directly is transcoded from the first error on") {
		val policy = PlaybackErrorPolicy(TestTimeSource())
		val channel = Any()

		policy.onError(channel, liveDirect = true) shouldBe withoutDirectStream.copy(liveDirectFailed = true, allowStreamCopy = true)
		policy.onError(channel, liveDirect = false) shouldBe withoutDirectStream
		policy.onError(channel, liveDirect = false) shouldBe PlaybackErrorDecision.GiveUp
	}

	test("the server's error codes map to their reason, anything else is unknown") {
		fun reason(code: PlaybackErrorCode) = StreamFailure.of(PlaybackInfoException(UUID.randomUUID(), code))

		reason(PlaybackErrorCode.NOT_ALLOWED) shouldBe StreamFailure.NOT_ALLOWED
		reason(PlaybackErrorCode.NO_COMPATIBLE_STREAM) shouldBe StreamFailure.NO_COMPATIBLE_STREAM
		reason(PlaybackErrorCode.RATE_LIMIT_EXCEEDED) shouldBe StreamFailure.RATE_LIMIT_EXCEEDED
		StreamFailure.of(IllegalStateException()) shouldBe StreamFailure.UNKNOWN
		StreamFailure.of(null) shouldBe StreamFailure.UNKNOWN
	}
})
