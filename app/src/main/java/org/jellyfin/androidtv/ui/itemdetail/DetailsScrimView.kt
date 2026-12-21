package org.jellyfin.androidtv.ui.itemdetail

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import org.jellyfin.androidtv.R

/**
 * Darkens the backdrop of the details page: solid on the left behind the text, fading out towards the right so the
 * sharp picture shows there, and dark again at the bottom behind the rows. [dim] darkens all of it while the rows
 * below the header have the focus.
 */
class DetailsScrimView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : View(context, attrs) {
	private val color = ContextCompat.getColor(context, R.color.tiefsee_background)
	private val horizontal = Paint()
	private val vertical = Paint()
	private val dimPaint = Paint().apply { color = this@DetailsScrimView.color }

	@Suppress("unused") // Animated by name
	var dim: Float = 0f
		set(value) {
			field = value.coerceIn(0f, 1f)
			invalidate()
		}

	private fun alpha(fraction: Float) = ColorUtils.setAlphaComponent(color, (fraction * 255).toInt())

	override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
		super.onSizeChanged(w, h, oldw, oldh)
		horizontal.shader = LinearGradient(
			0f, 0f, w.toFloat(), 0f,
			intArrayOf(color, alpha(0.92f), alpha(0.55f), alpha(0f)),
			floatArrayOf(0f, 0.3f, 0.5f, 0.75f),
			Shader.TileMode.CLAMP,
		)
		vertical.shader = LinearGradient(
			0f, 0f, 0f, h.toFloat(),
			intArrayOf(alpha(0.55f), alpha(0f), alpha(0f), color),
			floatArrayOf(0f, 0.18f, 0.5f, 0.85f),
			Shader.TileMode.CLAMP,
		)
	}

	override fun onDraw(canvas: Canvas) {
		canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), horizontal)
		canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vertical)
		if (dim > 0f) {
			dimPaint.alpha = (dim * 220).toInt()
			canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
		}
	}
}
