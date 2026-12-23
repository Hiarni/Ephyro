package org.jellyfin.androidtv.ui.browsing.composable.inforow

import androidx.compose.ui.graphics.Color
import org.jellyfin.androidtv.ui.base.EphyroColors

/**
 * Colors used in the [BaseItemInfoRow].
 */
object InfoRowColors {
	val Transparent = Color.Transparent to Color.White
	/** A tint of the accent with light text. */
	val Default get() = EphyroColors.Accent.copy(alpha = 0.25f) to EphyroColors.OnTint
	val Green = Color(0xB3089562) to Color.White
	val Red = Color(0xB3F2364D) to Color.White
}
