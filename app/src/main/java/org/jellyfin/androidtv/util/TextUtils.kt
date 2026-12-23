package org.jellyfin.androidtv.util

import androidx.core.text.HtmlCompat

/**
 * Remove HTML tags from string and return the plain representation.
 */
fun String.stripHtml(): String = HtmlCompat.fromHtml(this, HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
