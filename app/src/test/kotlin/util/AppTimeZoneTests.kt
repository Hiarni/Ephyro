package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.serializer.DateTimeSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class AppTimeZoneTests : FunSpec({
	val before = TimeZone.getDefault()
	afterTest { TimeZone.setDefault(before) }

	test("a chosen zone is the default everywhere, the one of the device stays known") {
		AppTimeZone.apply(AppTimeZone.AUTOMATIC)
		val device = TimeZone.getDefault().id
		AppTimeZone.apply("Asia/Tokyo")
		ZoneId.systemDefault() shouldBe ZoneId.of("Asia/Tokyo")
		AppTimeZone.system.id shouldBe device
		AppTimeZone.apply(AppTimeZone.AUTOMATIC)
		TimeZone.getDefault().id shouldBe device
	}

	test("times of the server are shown in the chosen zone and go back unchanged") {
		AppTimeZone.apply("America/New_York")
		val serializer = DateTimeSerializer()
		val time = Json.decodeFromString(serializer, "\"2026-07-01T18:00:00.0000000Z\"")
		time shouldBe LocalDateTime.of(2026, 7, 1, 14, 0)
		Json.decodeFromString(DateTimeSerializer(ZoneId.of("UTC")), Json.encodeToString(serializer, time)) shouldBe
			LocalDateTime.of(2026, 7, 1, 18, 0)
	}

	test("unknown zones do not count, Java would silently take them for GMT") {
		AppTimeZone.isKnown("Europe/Vienna") shouldBe true
		AppTimeZone.isKnown("Europe/Atlantis") shouldBe false
		AppTimeZone.isKnown(AppTimeZone.AUTOMATIC) shouldBe false
		AppTimeZone.isKnown(AppTimeZone.UTC) shouldBe true
	}

	test("zones are listed under their part of the world") {
		TimeZoneRegion.of("Europe/Vienna") shouldBe TimeZoneRegion.EUROPE
		TimeZoneRegion.of("Arctic/Longyearbyen") shouldBe TimeZoneRegion.EUROPE
		TimeZoneRegion.of("America/Argentina/Buenos_Aires") shouldBe TimeZoneRegion.AMERICA
		TimeZoneRegion.of("UTC").shouldBeNull()
		TimeZoneRegion.of("Etc/GMT+1").shouldBeNull()
		TimeZoneRegion.of("").shouldBeNull()
	}

	test("the distance from UTC follows summer time") {
		TimeZoneCities.offset("Europe/Vienna", Instant.parse("2026-12-23T00:00:00Z")) shouldBe "UTC+01:00"
		TimeZoneCities.offset("Europe/Vienna", Instant.parse("2026-07-01T00:00:00Z")) shouldBe "UTC+02:00"
		TimeZoneCities.offset("Asia/Kolkata", Instant.parse("2026-07-01T00:00:00Z")) shouldBe "UTC+05:30"
		TimeZoneCities.offset("UTC") shouldBe "UTC"
		TimeZoneCities.cityFromId("America/Argentina/Buenos_Aires") shouldBe "Buenos Aires"
	}
})
