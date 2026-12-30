package org.jellyfin.androidtv.ui.tv.library

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.tv.header.paddedTextStyle

private val ChipNormal get() = EphyroColors.Accent.copy(alpha = 0.15f)
internal val ChipText get() = EphyroColors.OnTint
private val ChipRadius = 18.dp
internal const val CHIP_FADE_MS = 200

/**
 * A Tiefsee chip: icon and text in a pill, violet when switched on, light lavender when focused. The ground fades
 * between them like the old selector; it is read while drawing, so the fade only redraws the chip.
 */
@Composable
fun LibraryChip(@DrawableRes icon: Int, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val background = animateColorAsState(
		targetValue = when {
			focused -> EphyroColors.Text
			active -> EphyroColors.Accent
			else -> ChipNormal
		},
		animationSpec = tween(CHIP_FADE_MS),
		label = "chip",
	)
	// The text colour switched at once (a colour state list does not fade)
	val content = if (focused || active) EphyroColors.Background else ChipText

	Row(
		modifier = modifier
			.drawBehind {
				val radius = ChipRadius.toPx().coerceAtMost(size.minDimension / 2)
				drawRoundRect(background.value, cornerRadius = CornerRadius(radius))
			}
			.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
			.padding(horizontal = 12.dp, vertical = 4.dp),
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(
			imageVector = ImageVector.vectorResource(icon),
			contentDescription = label,
			tint = content,
			modifier = Modifier.size(16.dp),
		)
		Text(text = label, fontSize = 13.sp, color = content, maxLines = 1, style = paddedTextStyle())
	}
}
