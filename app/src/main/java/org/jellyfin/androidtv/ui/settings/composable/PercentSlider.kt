package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RangeControl
import org.jellyfin.androidtv.ui.base.list.ListControl
import org.jellyfin.design.Tokens

/** A slider for a value in percent. [offset] is taken off the number shown beside it. */
@Composable
fun PercentSlider(
	value: Int,
	range: IntRange,
	default: Int,
	onChange: (Int) -> Unit,
	headingContent: @Composable () -> Unit,
	modifier: Modifier = Modifier,
	captionContent: (@Composable () -> Unit)? = null,
	step: Int = 5,
	offset: Int = 0,
) {
	val interactionSource = remember { MutableInteractionSource() }
	ListControl(
		headingContent = headingContent,
		captionContent = captionContent,
		interactionSource = interactionSource,
		modifier = modifier,
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			RangeControl(
				modifier = Modifier
					.height(4.dp)
					.weight(1f),
				interactionSource = interactionSource,
				min = range.first.toFloat(),
				max = range.last.toFloat(),
				stepForward = step.toFloat(),
				value = value.toFloat(),
				markers = listOf(default.toFloat()),
				onValueChange = { onChange(it.toInt().coerceIn(range)) },
			)

			Spacer(Modifier.width(Tokens.Space.spaceSm))

			Box(
				modifier = Modifier.sizeIn(minWidth = 48.dp),
				contentAlignment = Alignment.CenterEnd
			) {
				Text("${value - offset} %")
			}
		}
	}
}
