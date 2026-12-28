package org.jellyfin.androidtv.util

import android.content.Context
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.mockk

class HardwareBitmapFallbackTests : FunSpec({
	val tries = mutableListOf<Boolean>()

	class Chain(override val request: ImageRequest, val fails: (Boolean) -> Boolean) : Interceptor.Chain {
		override val size = Size.ORIGINAL
		override fun withRequest(request: ImageRequest) = Chain(request, fails)
		override fun withSize(size: Size) = this
		override suspend fun proceed(): ImageResult {
			tries += request.allowHardware
			return if (fails(request.allowHardware)) ErrorResult(null, request, IllegalStateException()) else mockk<SuccessResult>()
		}
	}

	fun chain(fails: (Boolean) -> Boolean) = Chain(ImageRequest.Builder(mockk<Context>(relaxed = true)).data("a").build(), fails)

	beforeTest { tries.clear() }

	test("without hardware bitmaps the picture is loaded again, and the next ones right away") {
		val fallback = HardwareBitmapFallback { false }
		fallback.intercept(chain { it }).shouldBeInstanceOf<SuccessResult>()
		tries shouldBe listOf(true, false)
		fallback.intercept(chain { it }).shouldBeInstanceOf<SuccessResult>()
		tries shouldBe listOf(true, false, false)
	}

	test("a picture that is missing on the server is not asked for twice") {
		HardwareBitmapFallback { true }.intercept(chain { true }).shouldBeInstanceOf<ErrorResult>()
		tries shouldBe listOf(true)
	}
})
