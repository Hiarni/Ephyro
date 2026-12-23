package org.jellyfin.androidtv.ui.livetv

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.SystemPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.java.KoinJavaComponent

/**
 * Content filters of the live TV guide. The settings dialog stores them in [SystemPreferences]; [load] picks up the
 * stored values.
 */
class GuideFilters(private val systemPreferences: SystemPreferences) {
	constructor() : this(KoinJavaComponent.get(SystemPreferences::class.java))

	var isMovies = false
		private set
	var isNews = false
		private set
	var isSeries = false
		private set
	var isKids = false
		private set
	var isSports = false
		private set

	/** "New only" */
	var isPremiere = false
		private set

	init {
		load()
	}

	fun load() {
		isMovies = systemPreferences[SystemPreferences.liveTvGuideFilterMovies]
		isNews = systemPreferences[SystemPreferences.liveTvGuideFilterNews]
		isSeries = systemPreferences[SystemPreferences.liveTvGuideFilterSeries]
		isKids = systemPreferences[SystemPreferences.liveTvGuideFilterKids]
		isSports = systemPreferences[SystemPreferences.liveTvGuideFilterSports]
		isPremiere = systemPreferences[SystemPreferences.liveTvGuideFilterPremiere]
	}

	private val flags get() = listOf(isMovies, isNews, isSeries, isKids, isSports, isPremiere)

	fun any() = flags.any { it }

	override fun equals(other: Any?) = other is GuideFilters && flags == other.flags
	override fun hashCode() = flags.hashCode()

	@Suppress("ComplexCondition", "ReturnCount")
	fun passesFilter(program: BaseItemDto): Boolean {
		if (!any()) return true

		val premiere = program.isPremiere == true
		val live = program.isLive == true
		val repeat = program.isRepeat == true

		// The first category of the program that is filtered decides
		if (isMovies && program.isMovie == true) return !isPremiere || premiere
		if (isNews && program.isNews == true) return !isPremiere || premiere || live || !repeat
		if (isSeries && program.isSeries == true) return !isPremiere || premiere || !repeat
		if (isKids && program.isKids == true) return !isPremiere || premiere
		if (isSports && program.isSports == true) return !isPremiere || premiere || live
		if (!isMovies && !isNews && !isSeries && !isKids && !isSports) {
			return isPremiere && (premiere || (program.isSeries == true && !repeat) || (program.isSports == true && live))
		}

		return false
	}

	/**
	 * The line below the guide grid: which programs are shown and for how many hours, e.g.
	 * "Content filtered. Showing channels with Movies, New only for next 4 hours".
	 */
	fun getStatusText(context: Context, hours: Int): String {
		val shown = if (any()) context.getString(R.string.lbl_guide_filter_active, getFilterNames(context).joinToString(", "))
		else context.getString(R.string.lbl_guide_filter_none)

		// The English hours text starts with a space, the German one does not
		return shown + " " + context.getString(R.string.lbl_tv_filter_status, hours).trim()
	}

	private fun getFilterNames(context: Context) = buildList {
		if (isMovies) add(context.getString(R.string.lbl_movies))
		if (isNews) add(context.getString(R.string.lbl_news))
		if (isSports) add(context.getString(R.string.lbl_sports))
		if (isSeries) add(context.getString(R.string.lbl_series))
		if (isKids) add(context.getString(R.string.lbl_kids))
		if (isPremiere) add(context.getString(R.string.lbl_new_only))
	}
}
