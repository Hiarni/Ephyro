package org.jellyfin.androidtv.ui.player.video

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

/** "0,5", without a sign. */
private fun tenths(delay: Duration): String = NumberFormat.getInstance().apply {
	minimumFractionDigits = 1
	maximumFractionDigits = 1
}.format(delay.absoluteValue.toDouble(DurationUnit.SECONDS))

/** "+0,5 s", for the menu. */
@Composable
fun subtitleDelayLabel(delay: Duration): String {
	val sign = when {
		delay > Duration.ZERO -> "+"
		delay < Duration.ZERO -> "−"
		else -> ""
	}
	return stringResource(R.string.player_subtitle_seconds, sign + tenths(delay))
}

/** The slim bar for moving the subtitles by [delay], with left and right. */
@Composable
fun SubtitleShiftBar(delay: Duration, modifier: Modifier = Modifier) = Row(
	horizontalArrangement = Arrangement.spacedBy(18.dp),
	verticalAlignment = Alignment.CenterVertically,
	modifier = modifier
		.background(EphyroColors.Surface.copy(alpha = 0.97f), CircleShape)
		.padding(horizontal = 22.dp, vertical = 11.dp),
) {
	Text("◀", fontSize = 14.sp, color = EphyroColors.TextMuted)
	Text(
		text = when {
			delay > Duration.ZERO -> stringResource(R.string.player_subtitle_later, tenths(delay))
			delay < Duration.ZERO -> stringResource(R.string.player_subtitle_earlier, tenths(delay))
			else -> stringResource(R.string.player_subtitle_in_time)
		},
		fontSize = 16.sp,
		color = EphyroColors.Text,
		textAlign = TextAlign.Center,
		// The arrows stay where they are while the number changes
		modifier = Modifier.widthIn(min = 230.dp),
	)
	Text("▶", fontSize = 14.sp, color = EphyroColors.TextMuted)
}
