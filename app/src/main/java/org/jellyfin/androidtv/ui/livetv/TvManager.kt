package org.jellyfin.androidtv.ui.livetv

import android.R.color.holo_blue_light
import android.content.Context
import android.graphics.Typeface
import android.text.format.DateUtils
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.ProgramGridCell
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.apiclient.EmptyResponse
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.java.KoinJavaComponent
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.function.Function

/**
 * [LiveTvRepository] for the Java code of the old video player, with the programs of the small guide it shows over the
 * picture. Goes away with that player.
 */
@Suppress("TooManyFunctions")
object TvManager {
	private var programs: Map<UUID, List<BaseItemDto>> = emptyMap()

	private val repository get() = KoinJavaComponent.get<LiveTvRepository>(LiveTvRepository::class.java)

	@JvmStatic
	fun getLastLiveTvChannel(): UUID? = repository.lastChannel

	@JvmStatic
	fun setLastLiveTvChannel(id: UUID) = repository.watched(id)

	@JvmStatic
	fun getPrevLiveTvChannel(): UUID? = repository.previousChannel

	@JvmStatic
	fun getAllChannels(): List<BaseItemDto> = repository.channels.value

	@JvmStatic
	fun getAllChannelsIndex(id: UUID?): Int = repository.indexOf(id)

	@JvmStatic
	fun getChannel(index: Int): BaseItemDto? = getAllChannels().getOrNull(index)

	@JvmStatic
	fun forceReload() = repository.invalidate()

	/** Forgets the channels and programs of the previous user. */
	fun onSessionChanged() {
		programs = emptyMap()
		repository.clear()
	}

	/** [response] gets the place of the last watched channel counted from 1, or 0. */
	@JvmStatic
	fun loadAllChannels(fragment: Fragment, response: Function<Int, Void?>) {
		fragment.viewLifecycleOwner.lifecycleScope.launch {
			val loaded = repository.loadChannels()
			response.apply(if (loaded) repository.indexOf(repository.lastChannel) + 1 else 0)
		}
	}

	/** Loads what runs on the channels from [first] to [last]. */
	@JvmStatic
	fun getProgramsAsync(fragment: Fragment, first: Int, last: Int, start: LocalDateTime, end: LocalDateTime, response: EmptyResponse) {
		val channels = getAllChannels().map { it.id }.filterIndexed { index, _ -> index in first..last }
		fragment.viewLifecycleOwner.lifecycleScope.launch {
			val loaded = channels.chunked(PROGRAM_CHANNEL_BATCH).map { repository.loadPrograms(it, start, end) }
			if (loaded.none { it == null }) programs = loaded.filterNotNull().fold(emptyMap()) { all, batch -> all + batch }
			response.onResponse()
		}
	}

	@JvmStatic
	fun getProgramsForChannel(id: UUID): List<BaseItemDto> = programs[id].orEmpty()

	@JvmStatic
	fun setTimelineRow(context: Context, row: LinearLayout, program: BaseItemDto) {
		row.removeAllViews()
		val start = program.startDate ?: return
		row.addView(TextView(context).apply { setText(R.string.lbl_on) })
		row.addView(TextView(context).apply {
			text = program.channelName
			setTypeface(null, Typeface.BOLD)
			@Suppress("DEPRECATION")
			setTextColor(context.resources.getColor(holo_blue_light))
		})
		row.addView(TextView(context).apply {
			val date = TimeUtils.getFriendlyDate(context, start)
			val relative = DateUtils.getRelativeTimeSpanString(
				start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
				System.currentTimeMillis(),
				0,
			)
			text = "$date @ ${context.getTimeFormatter().format(start)} ($relative)"
		})
	}

	/** Makes up or down go to the program of the other row that runs at the start of this one. */
	@JvmStatic
	fun setFocusParams(row: LinearLayout, other: LinearLayout, up: Boolean) {
		for (index in 0 until row.childCount) {
			val cell = row.getChildAt(index) as ProgramGridCell
			val neighbour = cellBeside(other, cell) ?: continue
			if (up) cell.nextFocusUpId = neighbour.id else cell.nextFocusDownId = neighbour.id
		}
	}

	private fun cellBeside(row: LinearLayout, cell: ProgramGridCell): ProgramGridCell? {
		val start = cell.program.startDate ?: return null
		return (0 until row.childCount)
			.map { row.getChildAt(it) as ProgramGridCell }
			.firstOrNull { it.program.endDate?.isAfter(start) == true }
	}
}
