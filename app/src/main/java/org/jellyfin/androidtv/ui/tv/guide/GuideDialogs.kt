package org.jellyfin.androidtv.ui.tv.guide

import android.content.Context
import android.text.format.DateUtils
import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.dialog.DialogBase
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuKey
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuKeys
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.androidtv.util.locale
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val DialogShape = RoundedCornerShape(16.dp)
private const val SUMMARY_LINES = 6

/** Days the calendar offers, and how many of them stand in a line. */
private const val DAYS = 15
private const val DAYS_PER_LINE = 5

private fun Modifier.startAt(initial: FocusRequester) =
	focusProperties { onEnter = { runCatching { initial.requestFocus() } } }.focusGroup()

/** "Today 20:15–21:45 · in 2 hours" */
internal fun GuideSelection.time(context: Context, now: LocalDateTime): String {
	val format = context.getTimeFormatter()
	val range = context.getString(R.string.lbl_time_range, format.format(start), format.format(end))
	val day = "${TimeUtils.getFriendlyDate(context, start)} $range"
	if (!start.isAfter(now)) return day
	val zone = ZoneId.systemDefault()
	val relative = DateUtils.getRelativeTimeSpanString(
		start.atZone(zone).toInstant().toEpochMilli(),
		now.atZone(zone).toInstant().toEpochMilli(),
		DateUtils.MINUTE_IN_MILLIS,
	)
	return "$day · $relative"
}

private val ProgramAction.text
	get() = when (this) {
		ProgramAction.TUNE -> R.string.lbl_tune_to_channel
		ProgramAction.RECORD -> R.string.lbl_record
		ProgramAction.CANCEL_RECORDING -> R.string.lbl_cancel_recording
		ProgramAction.RECORD_SERIES -> R.string.lbl_record_series
		ProgramAction.CANCEL_SERIES -> R.string.lbl_cancel_series
		ProgramAction.SERIES_SETTINGS -> R.string.lbl_series_settings
		ProgramAction.FAVORITE -> R.string.lbl_favorite
	}

/** What the recording of a program is about to do. */
private fun recordingLine(selection: GuideSelection, now: LocalDateTime, canRecord: Boolean): Int? {
	val program = selection.program
	return when {
		!selection.end.isAfter(now) -> R.string.lbl_program_ended
		!canRecord || program == null -> null
		program.timerId != null -> if (selection.start.isAfter(now)) R.string.msg_will_record else R.string.msg_recording_now
		program.seriesTimerId != null -> R.string.lbl_episode_not_record
		else -> null
	}
}

/** The window of a program: what it is, and what can be done with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProgramDialog(selection: GuideSelection, canRecord: Boolean, onAction: (ProgramAction) -> Unit, onClose: () -> Unit) =
	DialogBase(visible = true, onDismissRequest = onClose) {
		val context = LocalContext.current
		val now = remember(selection) { LocalDateTime.now() }
		val initial = remember { FocusRequester() }
		val keys = remember { ItemMenuKeys() }
		Column(
			modifier = Modifier
				.onPreviewKeyEvent { event ->
					val key = event.nativeKeyEvent
					when (keys.filter(key.keyCode, key.action, key.repeatCount)) {
						// PLAY belongs to the guide behind
						ItemMenuKey.Pass -> key.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || key.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
						ItemMenuKey.Drop -> true
						ItemMenuKey.Close -> {
							onClose()
							true
						}
					}
				}
				.width(620.dp)
				.background(JellyfinTheme.colorScheme.surface, DialogShape)
				.padding(28.dp)
				.startAt(initial),
		) {
			Text(
				text = selection.program?.name ?: stringResource(R.string.no_program_data),
				fontSize = 23.sp,
				color = EphyroColors.Text,
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
			Text(
				text = "${selection.channel.name.orEmpty()} · ${selection.time(context, now)}",
				fontSize = 14.sp,
				color = EphyroColors.TextSecondary,
				modifier = Modifier.padding(top = 4.dp),
			)
			recordingLine(selection, now, canRecord)?.let {
				Text(text = stringResource(it), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = EphyroColors.Pink, modifier = Modifier.padding(top = 4.dp))
			}
			selection.program?.overview?.takeIf { it.isNotBlank() }?.let {
				Text(
					text = it,
					fontSize = 15.sp,
					lineHeight = 21.sp,
					color = EphyroColors.Text,
					maxLines = SUMMARY_LINES,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.padding(top = 14.dp),
				)
			}
			FlowRow(
				horizontalArrangement = Arrangement.spacedBy(10.dp),
				verticalArrangement = Arrangement.spacedBy(10.dp),
				modifier = Modifier.padding(top = 22.dp),
			) {
				programActions(selection.program, selection.start, selection.end, now, canRecord).forEachIndexed { index, action ->
					val modifier = if (index == 0) Modifier.focusRequester(initial) else Modifier
					if (action == ProgramAction.FAVORITE) FavoriteButton(selection, modifier) { onAction(action) }
					else Button(onClick = { onAction(action) }, modifier = modifier) { Text(stringResource(action.text)) }
				}
			}
		}
	}

@Composable
private fun FavoriteButton(selection: GuideSelection, modifier: Modifier, onClick: () -> Unit) {
	val favorite = selection.channel.userData?.isFavorite == true
	IconButton(onClick = onClick, modifier = modifier) {
		Image(
			painter = painterResource(if (favorite) R.drawable.ic_heart_red else R.drawable.ic_heart),
			contentDescription = stringResource(if (favorite) R.string.lbl_remove_favorite else R.string.lbl_add_favorite),
			colorFilter = if (favorite) null else ColorFilter.tint(LocalTextStyle.current.color),
			modifier = Modifier.size(20.dp),
		)
	}
}

/** The days the guide can go to, today first. */
@Composable
fun DayDialog(onPick: (Int) -> Unit, onClose: () -> Unit) = DialogBase(visible = true, onDismissRequest = onClose) {
	val context = LocalContext.current
	val initial = remember { FocusRequester() }
	val today = remember { LocalDateTime.now() }
	val dates = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(context.locale) }
	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = Modifier
			.background(JellyfinTheme.colorScheme.surface, DialogShape)
			.padding(28.dp)
			.startAt(initial),
	) {
		Text(text = stringResource(R.string.lbl_select_date), fontSize = 20.sp, fontWeight = FontWeight.Medium, color = EphyroColors.Text)
		Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 18.dp)) {
			for (line in (0 until DAYS).chunked(DAYS_PER_LINE)) {
				Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
					for (day in line) {
						Button(
							onClick = {
								onClose()
								onPick(day)
							},
							shape = RoundedCornerShape(12.dp),
							modifier = if (day == 0) Modifier.focusRequester(initial) else Modifier,
						) {
							Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
								val date = today.plusDays(day.toLong())
								Text(TimeUtils.getFriendlyDate(context, date, true), maxLines = 1, textAlign = TextAlign.Center)
								Text(dates.format(date), fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center)
							}
						}
					}
				}
			}
		}
		Box { Button(onClick = onClose) { Text(stringResource(R.string.btn_cancel)) } }
	}
}
