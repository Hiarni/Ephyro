package org.jellyfin.playback.media3.exoplayer.audio

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

private class FakeEffectFactory : NightModeEffectFactory {
	val created = mutableListOf<Int>()
	val released = mutableListOf<Int>()
	var failing = false

	override fun create(audioSessionId: Int): NightModeEffect {
		if (failing) error("effect not supported")
		created += audioSessionId
		return NightModeEffect { released += audioSessionId }
	}
}

class AudioNightModeTests : FunSpec({
	test("bands are spread upwards and the last one ends at 20 kHz") {
		for (count in listOf(1, 3, 5, 6, 8)) {
			val cutoffs = (0 until count).map { nightModeBandCutoff(it, count) }
			cutoffs shouldBe cutoffs.sorted()
			cutoffs.last() shouldBe (20_000f plusOrMinus 1f)
			(cutoffs.first() > 150f) shouldBe true
		}
	}

	test("only the speech range is lifted") {
		nightModeSpeechGain(0f, 150f) shouldBe 0f
		nightModeSpeechGain(150f, 600f) shouldBe 3f
		nightModeSpeechGain(1_000f, 4_000f) shouldBe 3f
		nightModeSpeechGain(6_000f, 20_000f) shouldBe 0f
	}

	test("a video on session A gets an effect on A") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)

		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		factory.created shouldContainExactly listOf(11)
		factory.released.shouldBeEmpty()
		nightMode.isActive shouldBe true
	}

	test("the item can come before the session") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)

		nightMode.setItem(enabled = true, isVideo = true)
		factory.created.shouldBeEmpty()

		nightMode.setAudioSessionId(11)
		factory.created shouldContainExactly listOf(11)
	}

	test("a session change releases A and creates B") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)
		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		nightMode.setAudioSessionId(22)

		factory.created shouldContainExactly listOf(11, 22)
		factory.released shouldContainExactly listOf(11)
	}

	test("the same session or the same item again keeps the effect") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)
		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		factory.created shouldContainExactly listOf(11)
		factory.released.shouldBeEmpty()
	}

	test("night mode off releases the effect") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)
		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		nightMode.setItem(enabled = false, isVideo = true)

		factory.released shouldContainExactly listOf(11)
		nightMode.isActive shouldBe false
	}

	test("an audio item gets no effect") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)
		nightMode.setAudioSessionId(11)

		nightMode.setItem(enabled = true, isVideo = false)

		factory.created.shouldBeEmpty()
		nightMode.isActive shouldBe false
	}

	test("a video followed by music releases the effect") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)
		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		nightMode.setItem(enabled = true, isVideo = false)

		factory.released shouldContainExactly listOf(11)
	}

	test("stop releases the effect and the next video on the same session gets a new one") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)
		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		nightMode.stop()
		factory.released shouldContainExactly listOf(11)

		nightMode.setItem(enabled = true, isVideo = true)
		factory.created shouldContainExactly listOf(11, 11)
	}

	test("release releases the effect and forgets the session") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)
		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		nightMode.release()
		factory.released shouldContainExactly listOf(11)

		nightMode.setItem(enabled = true, isVideo = true)
		factory.created shouldContainExactly listOf(11)
		nightMode.isActive shouldBe false
	}

	test("an unset session gets no effect") {
		val factory = FakeEffectFactory()
		val nightMode = AudioNightMode(factory)

		nightMode.setAudioSessionId(0)
		nightMode.setItem(enabled = true, isVideo = true)

		factory.created.shouldBeEmpty()
	}

	test("factory errors are swallowed and playback goes on without the effect") {
		val factory = FakeEffectFactory().apply { failing = true }
		val nightMode = AudioNightMode(factory)

		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)
		nightMode.isActive shouldBe false

		// A later session works again
		factory.failing = false
		nightMode.setAudioSessionId(22)
		factory.created shouldContainExactly listOf(22)
		nightMode.isActive shouldBe true
	}

	test("release errors are swallowed and the next effect is still made") {
		val created = mutableListOf<Int>()
		val nightMode = AudioNightMode { id ->
			created += id
			NightModeEffect { error("already released") }
		}
		nightMode.setAudioSessionId(11)
		nightMode.setItem(enabled = true, isVideo = true)

		nightMode.setAudioSessionId(22)

		created shouldContainExactly listOf(11, 22)
		nightMode.isActive shouldBe true
	}
})
