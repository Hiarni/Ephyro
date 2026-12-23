package org.jellyfin.androidtv.update

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SpeedCompileTests : FunSpec({
	test("only Android 7 to 11 let the app ask for it, debug builds are left alone") {
		(21..36).filter { SpeedCompile.supported(it, debug = false) } shouldBe (24..30).toList()
		(21..36).none { SpeedCompile.supported(it, debug = true) } shouldBe true
	}

	test("the command is the one for adb and names only this app") {
		SpeedCompile.command("dev.hiarni.ephyro").joinToString(" ") shouldBe
			"/system/bin/cmd package compile -m speed -f dev.hiarni.ephyro"
	}

	test("only the answer Success counts") {
		SpeedCompile.succeeded("Success\n") shouldBe true
		SpeedCompile.succeeded("Failure: package dev.hiarni.ephyro could not be compiled\n") shouldBe false
		SpeedCompile.succeeded("java.lang.SecurityException: Success is not allowed") shouldBe false
		SpeedCompile.succeeded("") shouldBe false
	}
})
