package org.jellyfin.androidtv.ui.player.video

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
import java.text.NumberFormat
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** "0,5" or "0,25", without a sign. */
private fun seconds(delay: Duration): String = NumberFormat.getInstance().apply {
	minimumFractionDigits = 1
	maximumFractionDigits = 2
}.format(delay.absoluteValue.toDouble(DurationUnit.SECONDS))

/** "+0,5 s", for the menu. */
@Composable
fun delayLabel(delay: Duration): String {
	val sign = when {
		delay > Duration.ZERO -> "+"
		delay < Duration.ZERO -> "−"
		else -> ""
	}
	return stringResource(R.string.player_subtitle_seconds, sign + seconds(delay))
}

/** The slim bar for moving the subtitles by [delay], with left and right. */
@Composable
fun SubtitleShiftBar(delay: Duration, modifier: Modifier = Modifier) =
	ShiftBar(delay, R.string.player_subtitle_later, R.string.player_subtitle_earlier, R.string.player_subtitle_in_time, modifier)

/** The same for the sound. */
@Composable
fun AudioShiftBar(delay: Duration, modifier: Modifier = Modifier) =
	ShiftBar(delay, R.string.player_audio_later, R.string.player_audio_earlier, R.string.player_audio_in_time, modifier)

@Composable
private fun ShiftBar(
	delay: Duration,
	@StringRes later: Int,
	@StringRes earlier: Int,
	@StringRes inTime: Int,
	modifier: Modifier,
) = Row(
	horizontalArrangement = Arrangement.spacedBy(18.dp),
	verticalAlignment = Alignment.CenterVertically,
	modifier = modifier
		.background(EphyroColors.Surface.copy(alpha = 0.97f), CircleShape)
		.padding(horizontal = 22.dp, vertical = 11.dp),
) {
	Text("◀", fontSize = 14.sp, color = EphyroColors.TextMuted)
	Text(
		text = when {
			delay > Duration.ZERO -> stringResource(later, seconds(delay))
			delay < Duration.ZERO -> stringResource(earlier, seconds(delay))
			else -> stringResource(inTime)
		},
		fontSize = 16.sp,
		color = EphyroColors.Text,
		textAlign = TextAlign.Center,
		// The arrows stay where they are while the number changes
		modifier = Modifier.widthIn(min = 230.dp),
	)
	Text("▶", fontSize = 14.sp, color = EphyroColors.TextMuted)
}
