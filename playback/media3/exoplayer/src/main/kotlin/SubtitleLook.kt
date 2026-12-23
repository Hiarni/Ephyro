package org.jellyfin.playback.media3.exoplayer

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import androidx.annotation.OptIn
import androidx.core.graphics.TypefaceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView

/** How text subtitles look. Pictures and styled (ASS) subtitles bring their own look. */
data class SubtitleLook(
	val textColor: Int,
	val backgroundColor: Int,
	/** Transparent for no outline. */
	val outlineColor: Int,
	/** 100 to 1000, 400 is normal. */
	val weight: Int,
	/** In dp. */
	val size: Float,
	/** Room below, as part of the height. */
	val bottom: Float,
)

@OptIn(UnstableApi::class)
internal fun SubtitleView.apply(look: SubtitleLook, context: Context) {
	setStyle(
		CaptionStyleCompat(
			look.textColor,
			look.backgroundColor,
			Color.TRANSPARENT,
			if (Color.alpha(look.outlineColor) == 0) CaptionStyleCompat.EDGE_TYPE_NONE else CaptionStyleCompat.EDGE_TYPE_OUTLINE,
			look.outlineColor,
			TypefaceCompat.create(context, Typeface.DEFAULT, look.weight, false),
		)
	)
	setFixedTextSize(TypedValue.COMPLEX_UNIT_DIP, look.size)
	setBottomPaddingFraction(look.bottom)
}
