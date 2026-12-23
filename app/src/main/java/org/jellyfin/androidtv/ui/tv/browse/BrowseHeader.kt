package org.jellyfin.androidtv.ui.tv.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.tv.header.TvHeaderBar
import org.jellyfin.androidtv.ui.tv.header.endBeforeHeader
import org.jellyfin.androidtv.ui.tv.header.paddedTextStyle
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.hidesSpoilersOf
import org.koin.compose.koinInject

// Sizes of the old layout (enhanced_detail_browse.xml), in sp like there
private val TitleStart = 60.sp
private val TitleTop = 20.sp
private val TitleGap = 10.sp
private val InfoTop = 3.sp
private val InfoHeight = 20.sp
private val SummaryTop = 12.sp
private val SummaryWidth = 570.sp
private val SummaryHeight = 150.sp
private const val SUMMARY_LINES = 7
private val HeaderBottom = 5.sp
private val ClockEnd = 40.sp

/**
 * The top of an overview: the title with info row and summary of the selected [item], or [title] while there is none (on
 * a button), home and clock at the right. Without [details] only [title], for screens whose cards carry their texts.
 * The height never changes, so the rows below stay in place.
 */
@Composable
fun BrowseHeader(
	title: String,
	item: () -> BaseRowItem?,
	details: Boolean,
	headerFocus: FocusRequester,
	downFocus: FocusRequester,
	modifier: Modifier = Modifier,
) {
	val barWidth = remember { mutableIntStateOf(0) }
	Box(modifier = modifier.fillMaxWidth()) {
		Column(modifier = Modifier.padding(start = TitleStart.dp(), top = TitleTop.dp(), bottom = HeaderBottom.dp())) {
			val selected = if (details) item() else null
			val context = LocalContext.current
			Text(
				text = selected?.let { it.getName(context).orEmpty() } ?: title,
				fontSize = 32.sp,
				fontFamily = FontFamily.SansSerif,
				fontWeight = FontWeight.Light,
				color = EphyroColors.Text,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				style = paddedTextStyle(),
				modifier = Modifier.endBeforeHeader({ barWidth.intValue }, TitleGap),
			)
			if (details) BrowseDetails(selected)
		}
		TvHeaderBar(
			modifier = Modifier
				.align(Alignment.TopEnd)
				.onSizeChanged { barWidth.intValue = it.width }
				.padding(top = TitleTop.dp(), end = ClockEnd.dp()),
			focusRequester = headerFocus,
			downFocus = downFocus,
		)
	}
}

@Composable
private fun BrowseDetails(item: BaseRowItem?) {
	val context = LocalContext.current
	val markdown = koinInject<MarkdownRenderer>()
	val baseItem = item?.baseItem
	Box(
		contentAlignment = Alignment.CenterStart,
		modifier = Modifier
			.padding(top = InfoTop.dp())
			.height(InfoHeight.dp()),
	) {
		if (baseItem != null) BaseItemInfoRow(
			item = baseItem,
			mediaSource = baseItem.mediaSources?.firstOrNull(),
			includeRuntime = true,
		)
	}
	val userPreferences = koinInject<UserPreferences>()
	val summary = remember(item) {
		item?.takeUnless { userPreferences.hidesSpoilersOf(it.baseItem) }?.getSummary(context)
			?.let(markdown::toAnnotatedString) ?: AnnotatedString("")
	}
	Text(
		text = summary,
		fontSize = 16.sp,
		fontFamily = FontFamily.SansSerif,
		fontWeight = FontWeight.Light,
		color = EphyroColors.Text,
		maxLines = SUMMARY_LINES,
		overflow = TextOverflow.Ellipsis,
		style = paddedTextStyle(),
		modifier = Modifier
			.padding(top = SummaryTop.dp())
			.width(SummaryWidth.dp())
			.height(SummaryHeight.dp()),
	)
}

@Composable
private fun TextUnit.dp() = with(LocalDensity.current) { toDp() }
