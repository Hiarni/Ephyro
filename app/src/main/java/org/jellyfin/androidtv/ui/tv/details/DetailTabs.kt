package org.jellyfin.androidtv.ui.tv.details

import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowSpec
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.util.sdk.compat.canResume
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.extensions.ticks
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** Key of the tabs among the rows of a series. */
const val DETAIL_TABS = "tabs"

/** Key of the row of a season: this and its id. */
const val SEASON_ROW = "season:"

/** A tab of the page of a series: the row below shows what [spec] says. */
@Immutable
data class DetailTab(
	val spec: BrowseRowSpec,
	/** Null for cast, extras and all others. */
	val season: BaseItemDto? = null,
) {
	val key get() = spec.key

	/** The season was watched. */
	val done get() = season?.userData?.played == true
}

/** The tabs of a series and the one that is open. */
@Immutable
data class DetailTabs(val all: List<DetailTab>, val selected: DetailTab) {
	/**
	 * The rows in the order they are asked for: the open one, what belongs to the series, then the seasons nearby and
	 * those that were [asked] for before. A series may have thirty seasons, and every episode watched loads them again.
	 */
	fun loadOrder(asked: Set<String> = emptySet()): List<BrowseRowSpec> {
		val index = all.indexOf(selected)
		val others = all.withIndex().filter { it.index != index }
		return listOf(selected.spec) +
			others.filter { it.value.season == null }.map { it.value.spec } +
			others.filter { it.value.season != null && (abs(it.index - index) <= SEASONS_AHEAD || it.value.key in asked) }
				.sortedBy { abs(it.index - index) }
				.map { it.value.spec }
	}

	/** The tabs to show: a season always, all others once something is known ([filled]) to be behind them. */
	fun shown(filled: Set<String>): List<DetailTab> = all.filter { it.season != null || it.key == selected.key || it.key in filled }

	companion object {
		/** So many seasons to each side of the open tab are there before the focus gets to them. */
		private const val SEASONS_AHEAD = 2

		/**
		 * The tabs for the rows of a series, [rows]. Open is the one the user [chosen], or the season to go on with; null
		 * without any row.
		 */
		fun of(rows: List<BrowseRowSpec>, seasons: List<BaseItemDto>, chosen: String?, nextUp: BaseItemDto?): DetailTabs? {
			val byKey = seasons.associateBy { SEASON_ROW + it.id }
			val tabs = rows.map { DetailTab(it, byKey[it.key]) }
			val selected = tabs.firstOrNull { it.key == chosen }
				?: tabs.firstOrNull { it.season != null && it.season.id == nextUp?.seasonId }
				?: tabs.firstOrNull { it.season != null && !it.done && !it.season.isSpecials }
				?: tabs.firstOrNull { it.season != null }
				?: tabs.firstOrNull()
				?: return null
			return DetailTabs(tabs, selected)
		}

		/** Where the episodes of a season start: at the one to go on with, or the first one not seen. */
		fun start(episodes: List<BaseItemDto?>, nextUp: UUID?): Int {
			val next = episodes.indexOfFirst { it != null && it.id == nextUp }
			if (next >= 0) return next
			return episodes.indexOfFirst { it != null && it.userData?.played != true }.coerceAtLeast(0)
		}
	}
}

/** Season 0 of the server: its episodes belong to no season. */
val BaseItemDto.isSpecials get() = indexNumber == 0

/** The tabs as a row of the page. [opened]: the row of the [selected] one stands below. */
@Immutable
data class DetailTabsRow(val tabs: List<DetailTab>, val selected: String, val opened: Boolean) : TvColumnRow {
	override val key get() = DETAIL_TABS
	override val holdsNext get() = true
}

/** What stands below an episode among those of its season. */
object EpisodeTexts {
	/** "3. Name", "3–4. Name" for a double one; a special has no number that says anything. */
	fun title(episode: BaseItemDto): String? {
		val name = episode.name?.takeIf { it.isNotBlank() }
		val number = episode.indexNumber?.takeIf { episode.parentIndexNumber != 0 } ?: return name
		val end = episode.indexNumberEnd?.takeIf { it > number }
		val numbers = if (end == null) "$number." else "$number–$end."
		return if (name == null) numbers else "$numbers $name"
	}

	/** The length in minutes, at least one. */
	fun minutes(item: BaseItemDto): Int? = item.runTimeTicks?.ticks?.let(::minutes)

	/** The minutes left of an episode that was started; null for all others. */
	fun minutesLeft(item: BaseItemDto): Int? {
		if (!item.canResume) return null
		val position = item.userData?.playbackPositionTicks?.ticks ?: return null
		return item.runTimeTicks?.ticks?.let { minutes(it - position) }
	}

	private fun minutes(duration: Duration): Int? =
		if (duration <= Duration.ZERO) null else ceil(duration.toDouble(DurationUnit.MINUTES)).toInt()
}
