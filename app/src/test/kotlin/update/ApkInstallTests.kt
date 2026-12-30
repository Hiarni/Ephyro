package org.jellyfin.androidtv.update

import android.content.pm.PackageInstaller
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R

class ApkInstallTests : FunSpec({
	test("only the answer for the newest installation counts") {
		isOutdated(answered = 7, current = 8) shouldBe true
		isOutdated(answered = 8, current = 8) shouldBe false
	}

	test("an answer counts after a restart of the app, and one without a session") {
		isOutdated(answered = 7, current = null) shouldBe false
		isOutdated(answered = -1, current = 8) shouldBe false
	}

	test("a full device is told, and that the user cancelled") {
		failureMessage(PackageInstaller.STATUS_FAILURE_STORAGE) shouldBe R.string.update_error_storage
		failureMessage(PackageInstaller.STATUS_FAILURE_ABORTED) shouldBe R.string.update_error_aborted
		failureMessage(PackageInstaller.STATUS_FAILURE) shouldBe R.string.update_error_install
	}
})
