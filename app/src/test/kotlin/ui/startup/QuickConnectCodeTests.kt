package org.jellyfin.androidtv.ui.startup

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.startup.screen.formatQuickConnectCode

class QuickConnectCodeTests : FunSpec({
	test("groups the digits by three") {
		formatQuickConnectCode("420420") shouldBe "420 420"
		formatQuickConnectCode("4204") shouldBe "420 4"
		formatQuickConnectCode("") shouldBe ""
	}
})
