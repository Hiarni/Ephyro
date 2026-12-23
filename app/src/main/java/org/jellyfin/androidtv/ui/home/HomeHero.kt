package org.jellyfin.androidtv.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.motion.transitionsEnabled
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.hidesSpoilersOf
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject
import java.text.NumberFormat

// Height of the area above the rows, so the rows don't move when the selected item changes. It is 190 dp on a
// normal TV screen and follows the screen height, so a larger interface size still leaves room for a full row.
@Suppress("MagicNumber")
@Composable
private fun homeHeroHeight() = (LocalConfiguration.current.screenHeightDp * 0.35f).dp.coerceIn(140.dp, 240.dp)

/**
 * The large header of the home screen: title, year, runtime, rating, genres and two lines of plot of the selected item.
 * The item's backdrop is drawn behind it by the BackgroundService.
 */
@Composable
fun HomeHero(item: BaseRowItem?, modifier: Modifier = Modifier) {
	val userPreferences = koinInject<UserPreferences>()
	val lightMode = remember { userPreferences[UserPreferences.lightModeEnabled] }

	Box(
		contentAlignment = Alignment.BottomStart,
		modifier = modifier
			.fillMaxWidth()
			.height(homeHeroHeight())
			.padding(start = 56.dp, bottom = 12.dp),
	) {
		val baseItem = item?.baseItem
		if (lightMode || !transitionsEnabled()) HomeHeroContent(baseItem, userPreferences.hidesSpoilersOf(baseItem))
		else Crossfade(targetState = baseItem, animationSpec = tween(200), label = "hero") { HomeHeroContent(it, userPreferences.hidesSpoilersOf(it)) }
	}
}

@Composable
private fun HomeHeroContent(item: BaseItemDto?, hidesOverview: Boolean) {
	if (item == null) return
	val context = LocalContext.current

	Column(
		verticalArrangement = Arrangement.spacedBy(6.dp),
		modifier = Modifier.fillMaxWidth(0.55f),
	) {
		Text(
			text = item.seriesName?.takeIf { item.type == BaseItemKind.EPISODE } ?: item.name.orEmpty(),
			fontSize = 34.sp,
			color = Color.White,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)

		val meta = remember(item) { heroMeta(context, item) }
		if (meta.isNotEmpty() || item.communityRating != null || !item.genres.isNullOrEmpty()) {
			Row(
				horizontalArrangement = Arrangement.spacedBy(12.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				meta.forEach { Text(text = it, fontSize = 15.sp, color = EphyroColors.Accent, maxLines = 1) }

				item.communityRating?.let { rating ->
					val formatted = remember(rating) { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1; minimumFractionDigits = 1 }.format(rating) }
					Text(text = "★ $formatted", fontSize = 15.sp, color = Color(0xFFFBBF24), maxLines = 1)
				}

				item.genres.orEmpty().take(2).forEach { genre ->
					Text(
						text = genre,
						fontSize = 12.sp,
						color = EphyroColors.OnTint,
						maxLines = 1,
						modifier = Modifier
							.background(EphyroColors.Accent.copy(alpha = 0.18f), JellyfinTheme.shapes.extraSmall)
							.padding(horizontal = 6.dp, vertical = 1.dp),
					)
				}
			}
		}

		item.overview?.takeIf { it.isNotBlank() && !hidesOverview }?.let { overview ->
			val markdown = koinInject<MarkdownRenderer>()
			Text(
				text = remember(overview) { markdown.toAnnotatedString(overview) },
				fontSize = 14.sp,
				lineHeight = 20.sp,
				color = EphyroColors.TextSecondary,
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

// Episode number, year and runtime, each only when known
private fun heroMeta(context: android.content.Context, item: BaseItemDto): List<String> = buildList {
	if (item.type == BaseItemKind.EPISODE) {
		val season = item.parentIndexNumber
		val episode = item.indexNumber
		val number = if (season != null && episode != null) "S$season:E$episode" else null
		listOfNotNull(number, item.name).joinToString(" · ").takeIf { it.isNotEmpty() }?.let(::add)
	}

	item.productionYear?.let { add(it.toString()) }

	// Ticks are 100 ns
	val minutes = item.runTimeTicks?.let { (it / 600_000_000L).toInt() }
	if (minutes != null && minutes > 0) add(
		if (minutes >= 60) context.getString(R.string.hero_runtime_hours, minutes / 60, minutes % 60)
		else context.getString(R.string.hero_runtime_minutes, minutes)
	)
}
