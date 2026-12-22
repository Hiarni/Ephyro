package org.jellyfin.androidtv.ui.livetv

import android.content.Context
import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.SystemPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.util.UUID

private const val MOVIES = "guide_filter_movies"
private const val NEWS = "guide_filter_news"
private const val SERIES = "guide_filter_series"
private const val KIDS = "guide_filter_kids"
private const val SPORTS = "guide_filter_sports"
private const val PREMIERE = "guide_filter_premiere"

private fun program(
	movie: Boolean? = null,
	news: Boolean? = null,
	series: Boolean? = null,
	kids: Boolean? = null,
	sports: Boolean? = null,
	premiere: Boolean? = null,
	live: Boolean? = null,
	repeat: Boolean? = null,
) = BaseItemDto(
	id = UUID.randomUUID(),
	type = BaseItemKind.PROGRAM,
	isMovie = movie,
	isNews = news,
	isSeries = series,
	isKids = kids,
	isSports = sports,
	isPremiere = premiere,
	isLive = live,
	isRepeat = repeat,
)

/** Texts of the status line; [hours] is the hours text the way the language writes it. */
private fun textContext(hours: String, filters: String = "") = mockk<Context> {
	every { getString(R.string.lbl_movies) } returns "Movies"
	every { getString(R.string.lbl_news) } returns "News"
	every { getString(R.string.lbl_sports) } returns "Sports"
	every { getString(R.string.lbl_series) } returns "Series"
	every { getString(R.string.lbl_kids) } returns "Kids"
	every { getString(R.string.lbl_new_only) } returns "New only"
	every { getString(R.string.lbl_guide_filter_none) } returns "Showing all programs"
	every { getString(R.string.lbl_guide_filter_active, filters) } returns "Content filtered. Showing channels with $filters"
	every { getString(R.string.lbl_tv_filter_status, 4) } returns hours
	every { getString(R.string.lbl_tv_filter_status, 9) } returns hours
}

class GuideFiltersTests : FunSpec({
	// The stored values of the "systemprefs" file, by key
	val stored = mutableMapOf<String, Boolean>()
	val editor = mockk<SharedPreferences.Editor>()
	every { editor.putBoolean(any(), any()) } answers {
		stored[firstArg()] = secondArg()
		editor
	}
	every { editor.apply() } just runs
	val sharedPreferences = mockk<SharedPreferences> {
		every { getBoolean(any(), any()) } answers { stored[firstArg()] ?: secondArg() }
		every { edit() } returns editor
	}
	val context = mockk<Context> {
		every { getSharedPreferences("systemprefs", Context.MODE_PRIVATE) } returns sharedPreferences
	}
	val systemPreferences = SystemPreferences(context)

	fun filters(vararg keys: String): GuideFilters {
		stored.clear()
		keys.forEach { stored[it] = true }
		return GuideFilters()
	}

	beforeSpec {
		stopKoin()
		startKoin { modules(module { single { systemPreferences } }) }
	}

	afterSpec { stopKoin() }

	test("without filters every program passes") {
		val filters = filters()
		filters.any() shouldBe false
		filters.passesFilter(program()) shouldBe true
		filters.passesFilter(program(movie = true, repeat = true)) shouldBe true
	}

	test("filters are read from the stored keys when created and on load") {
		filters(PREMIERE).any() shouldBe true
		val filters = filters()
		stored[SPORTS] = true
		filters.any() shouldBe false
		filters.load()
		filters.any() shouldBe true
		filters.passesFilter(program(sports = true)) shouldBe true
		filters.passesFilter(program(movie = true)) shouldBe false
	}

	test("a single category passes only its programs") {
		filters(MOVIES).run {
			passesFilter(program(movie = true)) shouldBe true
			passesFilter(program(news = true)) shouldBe false
			passesFilter(program(movie = false)) shouldBe false
		}
		filters(NEWS).passesFilter(program(news = true, repeat = true)) shouldBe true
		filters(SERIES).passesFilter(program(series = true, repeat = true)) shouldBe true
		filters(KIDS).passesFilter(program(kids = true)) shouldBe true
		filters(SPORTS).passesFilter(program(sports = true)) shouldBe true
		filters(KIDS, SPORTS).passesFilter(program(series = true)) shouldBe false
	}

	test("new only narrows movies and kids to premieres") {
		filters(MOVIES, PREMIERE).run {
			passesFilter(program(movie = true, premiere = true)) shouldBe true
			passesFilter(program(movie = true, live = true)) shouldBe false
		}
		filters(KIDS, PREMIERE).run {
			passesFilter(program(kids = true, premiere = true)) shouldBe true
			passesFilter(program(kids = true)) shouldBe false
		}
	}

	test("new only keeps news that are premieres, live or no repeat") {
		filters(NEWS, PREMIERE).run {
			passesFilter(program(news = true, premiere = true, repeat = true)) shouldBe true
			passesFilter(program(news = true, live = true, repeat = true)) shouldBe true
			passesFilter(program(news = true)) shouldBe true
			passesFilter(program(news = true, repeat = true)) shouldBe false
		}
	}

	test("new only keeps series that are premieres or no repeat") {
		filters(SERIES, PREMIERE).run {
			passesFilter(program(series = true, premiere = true, repeat = true)) shouldBe true
			passesFilter(program(series = true)) shouldBe true
			passesFilter(program(series = true, repeat = true, live = true)) shouldBe false
		}
	}

	test("new only keeps sports that are premieres or live") {
		filters(SPORTS, PREMIERE).run {
			passesFilter(program(sports = true, premiere = true)) shouldBe true
			passesFilter(program(sports = true, live = true)) shouldBe true
			passesFilter(program(sports = true)) shouldBe false
		}
	}

	test("new only alone passes premieres, series without repeat and live sports") {
		filters(PREMIERE).run {
			any() shouldBe true
			passesFilter(program(premiere = true)) shouldBe true
			passesFilter(program(series = true)) shouldBe true
			passesFilter(program(sports = true, live = true)) shouldBe true
			passesFilter(program(series = true, repeat = true)) shouldBe false
			passesFilter(program(sports = true)) shouldBe false
			passesFilter(program(movie = true)) shouldBe false
			passesFilter(program(news = true, live = true)) shouldBe false
		}
	}

	test("the first matching category decides") {
		// A movie that is also news: the movie rule wins, so being live does not help it through
		filters(MOVIES, NEWS, PREMIERE).passesFilter(program(movie = true, news = true, live = true)) shouldBe false
		filters(MOVIES, NEWS, PREMIERE).passesFilter(program(news = true, live = true)) shouldBe true
	}

	test("the status line says that all programs are shown, followed by the hours") {
		filters().getStatusText(textContext(" for next 9 hours"), 9) shouldBe "Showing all programs for next 9 hours"
		filters().getStatusText(textContext("für die nächsten 9 Stunden"), 9) shouldBe "Showing all programs für die nächsten 9 Stunden"
	}

	test("the status line names the active filters in a fixed order") {
		filters(PREMIERE, SPORTS, MOVIES).getStatusText(textContext(" for next 4 hours", "Movies, Sports, New only"), 4) shouldBe
			"Content filtered. Showing channels with Movies, Sports, New only for next 4 hours"
		val all = "Movies, News, Sports, Series, Kids, New only"
		filters(KIDS, SERIES, SPORTS, NEWS, MOVIES, PREMIERE).getStatusText(textContext(" for next 4 hours", all), 4) shouldBe
			"Content filtered. Showing channels with $all for next 4 hours"
	}

	test("creating the filters stores nothing") {
		stored.clear()
		GuideFilters(systemPreferences).load()
		stored shouldBe emptyMap()
	}
})
