package org.jellyfin.androidtv.update

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class ApkInstallTests : FunSpec({
	test("only the answer for the newest installation counts") {
		isOutdated(answered = 7, current = 8) shouldBe true
		isOutdated(answered = 8, current = 8) shouldBe false
	}

	test("an answer counts after a restart of the app, and one without a session") {
		isOutdated(answered = 7, current = null) shouldBe false
		isOutdated(answered = -1, current = 8) shouldBe false
	}
})
