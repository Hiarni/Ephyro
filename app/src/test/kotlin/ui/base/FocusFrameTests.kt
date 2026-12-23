package org.jellyfin.androidtv.ui.base

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.Color
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.floats.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.ui.base.focus.FocusFrameBand
import org.jellyfin.androidtv.ui.base.focus.FocusFrameBandRect
import org.jellyfin.androidtv.ui.base.focus.FocusFrameChoice
import org.jellyfin.androidtv.ui.base.focus.FocusFrameLook
import org.jellyfin.androidtv.ui.base.focus.FocusFramePainters
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.customFocusFrameColor
import org.jellyfin.androidtv.ui.base.focus.drawFocusFrame
import org.jellyfin.androidtv.ui.base.focus.focusFrameBandRect
import org.jellyfin.androidtv.ui.base.focus.focusFrameBands
import org.jellyfin.androidtv.ui.base.focus.focusFrameColor
import org.jellyfin.androidtv.ui.base.focus.focusFrameReachDp

/** Density of a 1080p TV; a 2:3 poster of 150 dp height there is 200 x 300 px, the theme's corners 12 dp = 24 px. */
private const val DENSITY = 2f
private const val WIDTH = 200f
private const val HEIGHT = 300f
private const val RADIUS = 24f

class FocusFrameTests : FunSpec({
	fun bands(style: FocusFrameStyle, width: Float = WIDTH, height: Float = HEIGHT) =
		focusFrameBands(style, DENSITY, width, height)

	fun FocusFrameBand.start() = offset - width / 2
	fun FocusFrameBand.end() = offset + width / 2

	/**
	 * The bands of a fade lie side by side from the cover's edge towards [reach] px (negative: into the cover), none
	 * overlapping and none wider than 1.5 px. The last, all but invisible bands of the tail may be left out.
	 */
	fun List<FocusFrameBand>.shouldCover(reach: Float) {
		val sorted = sortedBy { kotlin.math.abs(it.offset) }
		val sign = if (reach < 0) -1f else 1f
		fun FocusFrameBand.near() = if (sign > 0) start() else end()
		fun FocusFrameBand.far() = if (sign > 0) end() else start()
		sorted.first().near() shouldBe (0f plusOrMinus 0.001f)
		sorted.zipWithNext { a, b -> b.near() shouldBe (a.far() plusOrMinus 0.001f) }
		val far = sorted.last().far() * sign
		far shouldBeLessThanOrEqual kotlin.math.abs(reach) + 0.001f
		far shouldBeGreaterThan kotlin.math.abs(reach) * 0.8f
		forEach { it.width shouldBeLessThanOrEqual 1.5f }
	}

	/** Alphas fall from the band at the cover's edge outwards (or inwards). */
	fun List<FocusFrameBand>.shouldFadeAwayFromEdge() {
		val byDistance = sortedBy { kotlin.math.abs(it.offset) }
		byDistance.zipWithNext { a, b -> (a.alpha >= b.alpha).shouldBeTrue() }
	}

	context("settings") {
		test("defaults are the halo in lavender, the custom hue lavender too") {
			UserPreferences.focusFrameStyle.defaultValue shouldBe FocusFrameStyle.HALO
			UserPreferences.focusFrameColor.defaultValue shouldBe FocusFrameColor.LAVENDER
			UserPreferences.focusFrameHue.defaultValue shouldBe 255
			FocusFrameLook.Default shouldBe FocusFrameLook(FocusFrameStyle.HALO, focusFrameColor(FocusFrameColor.LAVENDER, 0))
		}

		test("moon white is the colour of the frame so far") {
			focusFrameColor(FocusFrameColor.MOON_WHITE, 0) shouldBe EphyroColors.Text
		}

		test("presets map to their colours, whatever the hue") {
			val expected = mapOf(
				FocusFrameColor.MOON_WHITE to 0xFFF4F1FF,
				FocusFrameColor.LAVENDER to 0xFFC9B8FF,
				FocusFrameColor.SEA_BLUE to 0xFF8FB8FF,
				FocusFrameColor.TURQUOISE to 0xFF7FE0D6,
				FocusFrameColor.GOLD to 0xFFFFD98A,
				FocusFrameColor.ROSE to 0xFFFF9EC7,
				FocusFrameColor.CORAL to 0xFFFF8A7A,
				FocusFrameColor.LIME to 0xFFB6F08A,
			)
			expected.size shouldBe FocusFrameColor.entries.size - 1
			for ((preset, argb) in expected) {
				focusFrameColor(preset, 0) shouldBe Color(argb)
				focusFrameColor(preset, 200) shouldBe Color(argb)
			}
		}

		test("the custom colour is the hue at 35 % saturation and full value") {
			fun Color.shouldBeRgb(red: Float, green: Float, blue: Float) {
				this.red shouldBe (red plusOrMinus 0.01f)
				this.green shouldBe (green plusOrMinus 0.01f)
				this.blue shouldBe (blue plusOrMinus 0.01f)
				alpha shouldBe 1f
			}
			customFocusFrameColor(0).shouldBeRgb(1f, 0.65f, 0.65f)
			customFocusFrameColor(120).shouldBeRgb(0.65f, 1f, 0.65f)
			customFocusFrameColor(240).shouldBeRgb(0.65f, 0.65f, 1f)
			customFocusFrameColor(360) shouldBe customFocusFrameColor(0)
			customFocusFrameColor(-10) shouldBe customFocusFrameColor(350)
			focusFrameColor(FocusFrameColor.CUSTOM, 120) shouldBe customFocusFrameColor(120)
		}

		test("the look follows style and colour") {
			FocusFrameChoice(FocusFrameStyle.HALO, FocusFrameColor.GOLD, 10).look shouldBe
				FocusFrameLook(FocusFrameStyle.HALO, Color(0xFFFFD98A))
			FocusFrameChoice(FocusFrameStyle.LINE, FocusFrameColor.CUSTOM, 120).look shouldBe
				FocusFrameLook(FocusFrameStyle.LINE, customFocusFrameColor(120))
		}

		fun preferences(
			style: FocusFrameStyle = FocusFrameStyle.MOONGLOW,
			color: FocusFrameColor = FocusFrameColor.MOON_WHITE,
			hue: Int = 255,
		) = mockk<UserPreferences>(relaxed = true) {
			every { this@mockk[UserPreferences.focusFrameStyle] } returns style
			every { this@mockk[UserPreferences.focusFrameColor] } returns color
			every { this@mockk[UserPreferences.focusFrameHue] } returns hue
		}

		test("the stored settings are read once and shared as state") {
			val userPreferences = preferences(FocusFrameStyle.HALO, FocusFrameColor.CUSTOM, 400)
			val settings = FocusFrameSettings(userPreferences)

			settings.choice.value shouldBe FocusFrameChoice(FocusFrameStyle.HALO, FocusFrameColor.CUSTOM, 359)
			settings.look.value shouldBe FocusFrameLook(FocusFrameStyle.HALO, customFocusFrameColor(359))
			verify(exactly = 1) { userPreferences[UserPreferences.focusFrameStyle] }
		}

		test("a new style or colour is saved and shown at once") {
			val userPreferences = preferences()
			val settings = FocusFrameSettings(userPreferences)

			settings.setStyle(FocusFrameStyle.OFF)
			settings.setColor(FocusFrameColor.CORAL)

			verify { userPreferences[UserPreferences.focusFrameStyle] = FocusFrameStyle.OFF }
			verify { userPreferences[UserPreferences.focusFrameColor] = FocusFrameColor.CORAL }
			settings.look.value shouldBe FocusFrameLook(FocusFrameStyle.OFF, Color(0xFFFF8A7A))
		}

		test("turning the hue picks the custom colour") {
			val userPreferences = preferences(color = FocusFrameColor.GOLD)
			val settings = FocusFrameSettings(userPreferences)

			settings.setHue(120)

			verify { userPreferences[UserPreferences.focusFrameHue] = 120 }
			verify { userPreferences[UserPreferences.focusFrameColor] = FocusFrameColor.CUSTOM }
			settings.choice.value shouldBe FocusFrameChoice(FocusFrameStyle.MOONGLOW, FocusFrameColor.CUSTOM, 120)
			settings.look.value.color shouldBe customFocusFrameColor(120)

			settings.setHue(500)
			settings.choice.value.hue shouldBe 359
		}
	}

	context("bands") {
		test("line is the frame so far: 1.5 dp at 45 % just inside the edge") {
			val bands = bands(FocusFrameStyle.LINE)
			bands shouldHaveSize 1
			bands[0] shouldBe FocusFrameBand(offset = -1.5f, width = 3f, alpha = 0.45f)
			// The rectangle the old frame drew: inset by half the stroke, corners smaller by as much
			focusFrameBandRect(bands[0], WIDTH, HEIGHT, RADIUS) shouldBe FocusFrameBandRect(1.5f, 1.5f, 197f, 297f, 22.5f)
		}

		test("moonglow is a hairline at the edge and a shimmer fading out over 9 dp") {
			val bands = bands(FocusFrameStyle.MOONGLOW)
			bands.first() shouldBe FocusFrameBand(offset = -1f, width = 2f, alpha = 0.35f)
			val glow = bands.drop(1)
			glow.shouldCover(18f)
			glow.shouldFadeAwayFromEdge()
			glow.first().alpha shouldBe (0.26f plusOrMinus 0.01f)
			glow.last().alpha shouldBeLessThanOrEqual 0.01f
		}

		test("halo has no edge, only a wide glow fading out over 16 dp") {
			val bands = bands(FocusFrameStyle.HALO)
			bands.forEach { (it.start() >= 0f).shouldBeTrue() }
			bands.shouldCover(32f)
			bands.shouldFadeAwayFromEdge()
			bands.first().alpha shouldBe (0.27f plusOrMinus 0.01f)
		}

		test("inner glow falls 13 dp into the cover and 5 dp out of it") {
			val bands = bands(FocusFrameStyle.INNER_GLOW)
			val inside = bands.filter { it.offset < 0 }
			val outside = bands.filter { it.offset > 0 }
			inside.shouldCover(-26f)
			outside.shouldCover(10f)
			inside.shouldFadeAwayFromEdge()
			outside.shouldFadeAwayFromEdge()
			inside.maxOf { it.alpha } shouldBe (0.29f plusOrMinus 0.01f)
			outside.maxOf { it.alpha } shouldBe (0.13f plusOrMinus 0.01f)
		}

		test("inner glow reaches at most half way into a narrow banner") {
			val inside = bands(FocusFrameStyle.INNER_GLOW, width = 400f, height = 20f).filter { it.offset < 0 }
			inside.shouldCover(-10f)
			inside.forEach {
				val rect = focusFrameBandRect(it, 400f, 20f, RADIUS)
				rect.height shouldBeGreaterThan 0f
			}
		}

		test("off has no bands") {
			bands(FocusFrameStyle.OFF).shouldBeEmpty()
		}

		test("reach beyond the cover") {
			focusFrameReachDp(FocusFrameStyle.MOONGLOW) shouldBe 9f
			focusFrameReachDp(FocusFrameStyle.HALO) shouldBe 16f
			focusFrameReachDp(FocusFrameStyle.INNER_GLOW) shouldBe 5f
			focusFrameReachDp(FocusFrameStyle.LINE) shouldBe 0f
			focusFrameReachDp(FocusFrameStyle.OFF) shouldBe 0f
		}
	}

	context("outline") {
		test("rounded covers: every band keeps the cover's corners, grown or shrunk by its offset") {
			focusFrameBandRect(FocusFrameBand(5f, 1f, 0.1f), WIDTH, HEIGHT, RADIUS) shouldBe
				FocusFrameBandRect(-5f, -5f, 210f, 310f, 29f)
			focusFrameBandRect(FocusFrameBand(-10f, 1f, 0.1f), WIDTH, HEIGHT, RADIUS) shouldBe
				FocusFrameBandRect(10f, 10f, 180f, 280f, 14f)
			// Deeper inside than the corners are round: sharp
			focusFrameBandRect(FocusFrameBand(-30f, 1f, 0.1f), WIDTH, HEIGHT, RADIUS).radius shouldBe 0f
		}

		test("plain covers: sharp corners on and inside the edge, the distance's round corners outside") {
			val edge = bands(FocusFrameStyle.LINE).single()
			focusFrameBandRect(edge, WIDTH, HEIGHT, 0f) shouldBe FocusFrameBandRect(1.5f, 1.5f, 197f, 297f, 0f)
			focusFrameBandRect(FocusFrameBand(-6f, 1f, 0.1f), WIDTH, HEIGHT, 0f).radius shouldBe 0f
			focusFrameBandRect(FocusFrameBand(6f, 1f, 0.1f), WIDTH, HEIGHT, 0f) shouldBe
				FocusFrameBandRect(-6f, -6f, 212f, 312f, 6f)
		}

		test("every band is centred on the cover, whatever its size") {
			for ((width, height) in listOf(200f to 300f, 356f to 200f, 667f to 123f, 250f to 250f)) {
				for (style in FocusFrameStyle.entries) {
					for (band in focusFrameBands(style, DENSITY, width, height)) {
						val rect = focusFrameBandRect(band, width, height, RADIUS)
						(rect.left + rect.width / 2) shouldBe (width / 2 plusOrMinus 0.001f)
						(rect.top + rect.height / 2) shouldBe (height / 2 plusOrMinus 0.001f)
					}
				}
			}
		}
	}

	context("classic views") {
		val gold = Color(0xFFFFD98A)

		test("the line is drawn as on the Compose cards, moved to the card, in the frame's colour at 45 %") {
			val canvas = mockk<Canvas>(relaxed = true)
			val paint = mockk<Paint>(relaxed = true)
			canvas.drawFocusFrame(FocusFrameLook(FocusFrameStyle.LINE, gold), paint, 10f, 20f, WIDTH, HEIGHT, RADIUS, DENSITY)
			// 1.5 dp = 3 px just inside the edge: the stroke's middle 1.5 px in, the corners shrunk by as much
			verify(exactly = 1) { canvas.drawRoundRect(11.5f, 21.5f, 208.5f, 318.5f, 22.5f, 22.5f, paint) }
			verify { paint.color = 0xFFFFD98A.toInt() }
			verify { paint.alpha = 115 }
			verify { paint.strokeWidth = 3f }
		}

		test("every band of a glow is one stroke, nothing at all when the frame is off") {
			val canvas = mockk<Canvas>(relaxed = true)
			val paint = mockk<Paint>(relaxed = true)
			canvas.drawFocusFrame(FocusFrameLook(FocusFrameStyle.MOONGLOW, gold), paint, 0f, 0f, WIDTH, HEIGHT, RADIUS, DENSITY)
			val count = bands(FocusFrameStyle.MOONGLOW).size
			verify(exactly = count) { canvas.drawRoundRect(any(), any(), any(), any(), any(), any(), paint) }

			val off = mockk<Canvas>(relaxed = true)
			off.drawFocusFrame(FocusFrameLook(FocusFrameStyle.OFF, gold), paint, 0f, 0f, WIDTH, HEIGHT, RADIUS, DENSITY)
			verify(exactly = 0) { off.drawRoundRect(any(), any(), any(), any(), any(), any(), any()) }
		}
	}

	test("cards of the same size share one painter, another size or look gets its own") {
		val look = FocusFrameLook.Default
		val first = FocusFramePainters.get(look, WIDTH, HEIGHT, RADIUS, DENSITY)
		FocusFramePainters.get(look, WIDTH, HEIGHT, RADIUS, DENSITY) shouldBeSameInstanceAs first
		(FocusFramePainters.get(look, WIDTH + 1, HEIGHT, RADIUS, DENSITY) === first) shouldBe false
		(FocusFramePainters.get(look.copy(style = FocusFrameStyle.MOONGLOW), WIDTH, HEIGHT, RADIUS, DENSITY) === first) shouldBe false
	}
})
