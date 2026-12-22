package org.jellyfin.androidtv.ui.card

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.databinding.ViewCardMediaInfoBinding
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.drawFocusFrame
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

class MediaInfoCardView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyleAttr: Int = 0,
	defStyleRes: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr, defStyleRes), KoinComponent {
	private val binding = ViewCardMediaInfoBinding.inflate(LayoutInflater.from(getContext()), this, true)

	// The focus frame of the cards (Personalization), shared state read only while the focused card draws
	private val focusFrame = get<FocusFrameSettings>().look
	private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
	private val frameRadius = resources.getDimension(R.dimen.media_info_card_radius)

	init {
		// Room around each card: the selected card grows and would otherwise touch or cover its neighbours
		val space = dp(14)
		setPadding(space, dp(10), space, dp(10))
		clipToPadding = false
		// Only this frame takes focus. Without these two lines Android draws its own grey square around the frame
		// and the card's own focused look (lighter surface, light edge) never shows
		if (AndroidVersion.isAtLeastO) defaultFocusHighlightEnabled = false
		binding.root.isDuplicateParentStateEnabled = true
	}

	override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
		super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
		invalidate()
	}

	/** The focus frame around the card (the inner layout with the rounded surface), above it and reaching past it. */
	override fun dispatchDraw(canvas: Canvas) {
		super.dispatchDraw(canvas)
		if (!isFocused) return
		val card = binding.root
		canvas.drawFocusFrame(
			look = focusFrame.value,
			paint = framePaint,
			left = card.left.toFloat(),
			top = card.top.toFloat(),
			width = card.width.toFloat(),
			height = card.height.toFloat(),
			radius = frameRadius,
			density = resources.displayMetrics.density,
		)
	}

	private val secondary = ContextCompat.getColor(context, R.color.tiefsee_text_secondary)
	private val primary = ContextCompat.getColor(context, R.color.tiefsee_text)

	fun setCard(card: MediaInfoCard) {
		binding.lines.removeAllViews()
		binding.pills.removeAllViews()
		val stream = card.streams.first()

		when (card.type) {
			MediaStreamType.VIDEO -> setVideo(stream)
			MediaStreamType.AUDIO -> setAudio(card.number, stream)
			else -> setSubtitles(card.streams)
		}
	}

	private fun setVideo(stream: MediaStream) {
		binding.kindIcon.setImageResource(R.drawable.ic_movie)
		binding.kind.setText(R.string.tech_video)
		binding.title.text = join(MediaInfoFormat.videoCodec(stream.codec), MediaInfoFormat.resolutionLabel(stream.width, stream.height))

		if (stream.width != null && stream.height != null) addLine(R.string.tech_resolution, "${stream.width} × ${stream.height}")
		(stream.realFrameRate ?: stream.averageFrameRate)?.let { addLine(R.string.tech_framerate, MediaInfoFormat.frameRate(it)) }
		join(stream.aspectRatio, MediaInfoFormat.videoRange(stream.videoRangeType))?.let { addLine(R.string.tech_format, it) }
		stream.bitRate?.takeIf { it > 0 }?.let { addLine(R.string.tech_bitrate, MediaInfoFormat.bitrate(it)) }

		stream.profile?.takeIf { it.isNotBlank() }?.let { addPill(it) }
		stream.bitDepth?.takeIf { it > 8 }?.let { addPill("$it Bit") }
		if (stream.isInterlaced) addPill(context.getString(R.string.tech_interlaced))
	}

	private fun setAudio(number: Int, stream: MediaStream) {
		binding.kindIcon.setImageResource(R.drawable.ic_select_audio)
		binding.kind.text = context.getString(R.string.tech_audio, number)
		val language = MediaInfoFormat.language(context, stream.language) ?: context.getString(R.string.tech_unknown_language)
		binding.title.text = join(language, join(MediaInfoFormat.audioCodec(stream), MediaInfoFormat.channels(stream), " "))

		stream.channels?.let { addLine(R.string.tech_channels, it.toString()) }
		stream.sampleRate?.takeIf { it > 0 }?.let { addLine(R.string.tech_samplerate, MediaInfoFormat.sampleRate(it)) }
		stream.bitDepth?.takeIf { it > 0 }?.let { addLine(R.string.tech_bitdepth, "$it Bit") }
		stream.bitRate?.takeIf { it > 0 }?.let { addLine(R.string.tech_bitrate, MediaInfoFormat.bitrate(it)) }

		addFlags(stream)
	}

	private fun setSubtitles(streams: List<MediaStream>) {
		binding.kindIcon.setImageResource(R.drawable.ic_select_subtitle)
		binding.kind.setText(R.string.tech_subtitles)
		val first = streams.first()
		binding.title.text = join(subtitleName(first), MediaInfoFormat.subtitleCodec(first.codec))

		val rest = streams.drop(1)
		rest.take(MAX_LINES).forEach { addLine(subtitleName(it), MediaInfoFormat.subtitleCodec(it.codec).orEmpty()) }
		if (rest.size > MAX_LINES) addLine(context.getString(R.string.tech_more, rest.size - MAX_LINES), "")

		addFlags(first)
	}

	private fun subtitleName(stream: MediaStream): String {
		val language = MediaInfoFormat.language(context, stream.language) ?: context.getString(R.string.tech_unknown_language)
		return if (stream.isForced) "$language (${context.getString(R.string.tech_forced)})" else language
	}

	private fun addFlags(stream: MediaStream) {
		if (stream.isDefault) addPill(context.getString(R.string.tech_default))
		if (stream.isForced && stream.type != MediaStreamType.SUBTITLE) addPill(context.getString(R.string.tech_forced))
		if (stream.isExternal) addPill(context.getString(R.string.tech_external))
	}

	private fun join(a: String?, b: String?, separator: String = " · "): String? =
		listOfNotNull(a?.takeIf { it.isNotBlank() }, b?.takeIf { it.isNotBlank() }).joinToString(separator).ifEmpty { null }

	private fun addLine(label: Int, value: String) = addLine(context.getString(label), value)

	private fun addLine(label: String, value: String) {
		val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
		row.addView(text(label, secondary), LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
		row.addView(text(value, primary).apply { gravity = Gravity.END })
		binding.lines.addView(row)
	}

	private fun addPill(label: String) {
		val pill = text(label, primary).apply {
			setBackgroundResource(R.drawable.media_info_pill)
			setPadding(dp(7), dp(1), dp(7), dp(1))
		}
		val params = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) }
		binding.pills.addView(pill, params)
	}

	private fun text(value: String, color: Int) = TextView(context).apply {
		text = value
		setTextColor(color)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
		maxLines = 1
		setLineSpacing(0f, 1.25f)
	}

	private fun dp(value: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

	private companion object {
		const val MAX_LINES = 5
	}
}
