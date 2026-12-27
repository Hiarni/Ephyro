package org.jellyfin.androidtv.ui.player.video

import android.widget.Toast
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.ui.tv.guide.ProgramAction
import org.jellyfin.androidtv.ui.tv.details.DetailServer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class LiveRecordingTests : FunSpec({
	beforeTest {
		mockkStatic(Toast::class)
		every { Toast.makeText(any(), any<Int>(), any()) } returns mockk(relaxed = true)
	}
	afterTest { unmockkStatic(Toast::class) }

	test("the answer to a recording does not bring back the program of the channel before") {
		runTest {
			val (first, second) = List(2) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PROGRAM) }
			val answer = CompletableDeferred<Unit>()
			val server = mockk<DetailServer> {
				coEvery { program(first.id) } returns first.copy(timerId = "timer")
				coEvery { program(second.id) } returns second
				coEvery { record(first.id) } coAnswers { answer.await() }
			}
			val recording = LiveRecording(server, mockk(relaxed = true), null, backgroundScope, mockk())
			recording.follow(first)
			recording.run(ProgramAction.RECORD)
			runCurrent()
			recording.follow(second)
			answer.complete(Unit)
			runCurrent()
			recording.program?.id shouldBe second.id
			recording.recording shouldBe false
		}
	}
})
