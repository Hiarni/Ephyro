package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

// One component of pure red (0xFF0000): every pixel decodes to exactly that colour
private const val RED_HASH = "00TI:j"

// The 4 x 3 example hash of the BlurHash reference implementation
private const val EXAMPLE_HASH = "LEHV6nWB2yk8pyo0adR*.7kCMdnj"

class BlurHashDecoderTests : FunSpec({
	test("a single-colour hash decodes to that colour in every pixel") {
		val pixels = BlurHashDecoder.decodePixels(RED_HASH, 4, 3)
		pixels shouldNotBe null
		pixels!!.size shouldBe 12
		pixels.all { it == 0xFFFF0000.toInt() } shouldBe true
	}

	test("a real hash decodes to opaque pixels of the requested size, the same every time") {
		val first = BlurHashDecoder.decodePixels(EXAMPLE_HASH, 57, 32)
		val second = BlurHashDecoder.decodePixels(EXAMPLE_HASH, 57, 32)
		first!!.size shouldBe 57 * 32
		first.all { it ushr 24 == 0xFF } shouldBe true
		first.toList() shouldBe second!!.toList()
		// Not a flat colour: the hash has detail
		first.toSet().size shouldNotBe 1
	}

	test("well-formed hashes are valid") {
		BlurHashDecoder.isValid(RED_HASH) shouldBe true
		BlurHashDecoder.isValid(EXAMPLE_HASH) shouldBe true
	}

	test("broken hashes are invalid and decode to nothing instead of crashing") {
		val broken = listOf(
			null,
			"",
			"00TI:",
			// One character short and one too many for its 4 x 3 components
			EXAMPLE_HASH.dropLast(1),
			"$EXAMPLE_HASH~",
			// Characters outside the BlurHash alphabet
			"00TI:ä",
			"00TI j",
		)
		broken.forEach { hash ->
			BlurHashDecoder.isValid(hash) shouldBe false
			BlurHashDecoder.decodePixels(hash, 32, 32) shouldBe null
			// Returns before creating a bitmap, so this runs without the platform
			BlurHashDecoder.decode(hash, 32, 32) shouldBe null
		}
	}

	test("an empty or negative size decodes to nothing") {
		BlurHashDecoder.decodePixels(RED_HASH, 0, 32) shouldBe null
		BlurHashDecoder.decodePixels(RED_HASH, 32, 0) shouldBe null
		BlurHashDecoder.decodePixels(RED_HASH, -1, 32) shouldBe null
	}
})
