package org.jellyfin.androidtv.ui.base.clock

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.constant.ClockStyle
import org.jellyfin.androidtv.preference.constant.FocusFrameColor

class ClockTests : FunSpec({
	test("hours to 12 have no zero o'clock") {
		fun hour(hour: Int) = ClockTime(hour, 5, 0, twelveHours = true).hourText
		listOf(0, 1, 11, 12, 13, 23).map(::hour) shouldBe listOf("12", "1", "11", "12", "1", "11")
	}

	test("hours to 24 and two digits for the minute") {
		val time = ClockTime(0, 5, 9)
		time.hourText shouldBe "0"
		time.minuteText shouldBe "05"
		time.secondText shouldBe "09"
	}

	test("the hands stand between the marks") {
		val time = ClockTime(20, 45, 30)
		time.hourAngle shouldBe 262.5f
		time.minuteAngle(seconds = false) shouldBe 270f
		time.minuteAngle(seconds = true) shouldBe 273f
		time.secondAngle shouldBe 180f
		ClockTime(12, 0, 0).hourAngle shouldBe 0f
	}

	test("a clock is made smaller only where it does not fit") {
		clockScale(ClockLook(size = 150), 80.dp) shouldBe 1.5f
		clockScale(ClockLook(style = ClockStyle.RING, size = 100), 80.dp) shouldBe 1f
		clockScale(ClockLook(style = ClockStyle.RING, size = 150), 80.dp) shouldBeLessThan 1.3f
		clockScale(ClockLook(style = ClockStyle.RING, size = 300), Dp.Infinity) shouldBe 3f
	}

	test("the default is as white as it always was") {
		ClockLook().drawColor shouldBe Color.White
		ClockLook(color = FocusFrameColor.GOLD).drawColor shouldBe Color(0xFFFFD98A)
	}
})
