package org.jellyfin.androidtv.util

import android.content.Context
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.UnderlineSpan
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import io.noties.markwon.Markwon
import io.noties.markwon.core.spans.EmphasisSpan
import io.noties.markwon.core.spans.StrongEmphasisSpan
import io.noties.markwon.html.HtmlPlugin

class MarkdownRenderer(context: Context) {
	private val markwon = Markwon.builder(context)
		.usePlugin(HtmlPlugin.create())
		.build()

	/**
	 * Convert string with markdown and HTML to a [Spanned].
	 */
	fun toMarkdownSpanned(input: String): Spanned = markwon.toMarkdown(input)

	/** The same for Compose: bold, italic, underlined and struck out text. */
	fun toAnnotatedString(input: String): AnnotatedString {
		val spanned = toMarkdownSpanned(input)
		return buildAnnotatedString {
			append(spanned.toString())
			for (span in spanned.getSpans(0, spanned.length, Any::class.java)) {
				val style = span.toSpanStyle() ?: continue
				addStyle(style, spanned.getSpanStart(span), spanned.getSpanEnd(span))
			}
		}
	}

	private fun Any.toSpanStyle(): SpanStyle? = when (this) {
		is StrongEmphasisSpan -> SpanStyle(fontWeight = FontWeight.Bold)
		is EmphasisSpan -> SpanStyle(fontStyle = FontStyle.Italic)
		is UnderlineSpan -> SpanStyle(textDecoration = TextDecoration.Underline)
		is StrikethroughSpan -> SpanStyle(textDecoration = TextDecoration.LineThrough)
		else -> null
	}
}
