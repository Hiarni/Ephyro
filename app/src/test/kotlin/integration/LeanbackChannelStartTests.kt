package org.jellyfin.androidtv.integration

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify

class LeanbackChannelStartTests : FunSpec({
	beforeTest { mockkObject(LeanbackChannelWorker.Companion) }
	afterTest { unmockkObject(LeanbackChannelWorker.Companion) }

	fun start(wanted: Boolean): WorkManager {
		every { LeanbackChannelWorker.isWanted(any(), any()) } returns wanted
		return mockk<WorkManager>(relaxed = true).also { LeanbackChannelWorker.onAppStart(mockk(), it, mockk()) }
	}

	test("starting the app leaves other work running, the speed compile after an update is one") {
		listOf(true, false).forEach { wanted -> verify(exactly = 0) { start(wanted).cancelAllWork() } }
	}

	test("the channels are updated at every start, but not while the home screen comes up") {
		val request = slot<PeriodicWorkRequest>()
		val workManager = start(wanted = true)
		verify { workManager.enqueueUniquePeriodicWork(any(), ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, capture(request)) }
		request.captured.workSpec.initialDelay shouldBeGreaterThan 10_000L
	}

	test("turned off by a restored backup: no more updates, and the channels go") {
		val workManager = start(wanted = false)
		verify { workManager.cancelUniqueWork(any()) }
		verify { workManager.enqueueUniqueWork(any(), any(), any<androidx.work.OneTimeWorkRequest>()) }
		verify(exactly = 0) { workManager.enqueueUniquePeriodicWork(any(), any(), any()) }
	}
})
