package org.jellyfin.androidtv.update

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

class UpdaterTest : FunSpec({
	val b64: (String) -> ByteArray = { Base64.getDecoder().decode(it) }

	fun keys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

	// Like the signing tool on the PC (.NET): signature as r||s, not DER
	fun sig(k: KeyPair, name: String, sha: String) = name + " " + Base64.getEncoder().encodeToString(
		Signature.getInstance("SHA256withECDSAinP1363Format").run {
			initSign(k.private)
			update("$name\n$sha".toByteArray())
			sign()
		},
	)

	test("only signed packages of exactly this version are trusted") {
		val k = keys()
		val pub = Base64.getEncoder().encodeToString(k.public.encoded)
		val sha = "a".repeat(64)
		val apk = "Ephyro-v9.9.9.apk"
		val block = { line: String -> "Notes\n\n<!-- gimbo-signature\n$line\n-->\n" }

		// Many signatures, so r or s with a leading 0 or a set sign bit show up as well
		repeat(40) { Updater.trusted("v9.9.9", apk, sha, block(sig(k, apk, sha)), pub, b64) shouldBe true }
		Updater.trusted("v9.9.9", apk, sha, "Notes", pub, b64) shouldBe false
		Updater.trusted("v9.9.9", apk, null, block(sig(k, apk, sha)), pub, b64) shouldBe false
		Updater.trusted("v9.9.9", apk, sha, block(sig(k, apk, "b".repeat(64))), pub, b64) shouldBe false
		Updater.trusted("v9.9.9", apk, sha, block(sig(keys(), apk, sha)), pub, b64) shouldBe false
		val old = "Ephyro-v1.0.0.apk"
		Updater.trusted("v9.9.9", old, sha, block(sig(k, old, sha)), pub, b64) shouldBe false
		Updater.trusted("v9.9.9", apk, sha, block("$apk AAAA"), pub, b64) shouldBe false
	}

	test("the built-in release key is a valid P-256 key") {
		KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64(Updater.RELEASE_KEY))).algorithm shouldBe "EC"
	}

	test("version comparison") {
		Updater.isNewer("0.1.0", "0.2.0") shouldBe true
		Updater.isNewer("0.1.0", "v0.1.1") shouldBe true
		Updater.isNewer("0.9.0", "0.10.0") shouldBe true
		Updater.isNewer("0.2.0", "0.1.9") shouldBe false
		Updater.isNewer("0.2.0", "0.2.0") shouldBe false
		Updater.isNewer("0.2.0-beta.1", "0.2.0") shouldBe true
		Updater.isNewer("0.2.0", "0.2.0-beta.2") shouldBe false
		Updater.isNewer("0.2.0-beta.1", "0.2.0-beta.2") shouldBe true
		Updater.isNewer("", "0.2.0") shouldBe false
	}

	test("a GitHub limit holds until its end, but not forever when the clock was turned back") {
		val now = 1_000_000_000_000L
		Updater.limited(now + 60_000, now) shouldBe true
		Updater.limited(now - 1, now) shouldBe false
		Updater.limited(now + 30L * 24 * 60 * 60 * 1000, now) shouldBe false
	}

	// German may contain " · " itself, English may not: the last separator splits them
	test("release notes in the user's language") {
		val info = UpdateInfo("0.2.0", "", 0, "Intro\n- Flüssiger · Smoother\n- Staffel 1 · Folge 2 · Season 1, episode 2\nno point", "a".repeat(64))
		Updater.notesFor(info, "de") shouldBe listOf("Flüssiger", "Staffel 1 · Folge 2")
		Updater.notesFor(info, "en") shouldBe listOf("Smoother", "Season 1, episode 2")
	}
})
