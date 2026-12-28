package org.jellyfin.androidtv.ui.tv.browse

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseItemPersonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ChapterItemInfoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.SeriesTimerInfoDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.details.EpisodeTexts
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.LocationType

class CardBrowseRowFactory(
	private val context: Context,
	api: ApiClient,
	settings: CardSettings,
) : BrowseRowFactory {
	private val cards = CardModelFactory(context.applicationContext, api, settings)

	override fun title(title: BrowseRowTitle): String = when (title) {
		is BrowseRowTitle.Resource ->
			if (title.argument == null) context.getString(title.id) else context.getString(title.id, title.argument)

		is BrowseRowTitle.Text -> title.text
		is BrowseRowTitle.Day -> TimeUtils.getFriendlyDate(context, title.date, relative = true)
	}

	override fun entry(style: BrowseCardStyle, content: BrowseContent, key: String): RowEntry {
		val list = CardListStyle(
			imageType = style.imageType,
			staticHeight = style.height,
			showInfo = style.showInfo,
			recordings = style.recordings,
			round = style.round,
		)
		return when (content) {
			is BrowseContent.Item -> content.rowItem(style).let { row ->
				val card = cards.create(row, list, key)
				RowEntry(row, if (style.episodes) card.ofEpisode(content.item) else card)
			}

			is BrowseContent.Timer ->
				SeriesTimerInfoDtoBaseRowItem(content.timer).let { RowEntry(it, cards.create(it, list, key)) }

			is BrowseContent.Person ->
				BaseItemPersonBaseRowItem(content.person).let { RowEntry(it, cards.create(it, list, key)) }

			is BrowseContent.Chapter ->
				ChapterItemInfoBaseRowItem(content.chapter).let { RowEntry(it, cards.create(it, list, key)) }

			is BrowseContent.Button -> with(content.button) {
				GridButtonBaseRowItem(GridButton(id, context.getString(text), image)).let { RowEntry(it, cards.button(it, key, style.height)) }
			}
		}
	}

	/** Series and season are known here: number and name, and below them how long it takes. */
	private fun CardModel.ofEpisode(episode: BaseItemDto): CardModel {
		val left = EpisodeTexts.minutesLeft(episode)
		val length = EpisodeTexts.minutes(episode)
		val air = episode.premiereDate.takeIf { episode.locationType == LocationType.VIRTUAL }
		return copy(
			title = EpisodeTexts.title(episode) ?: title,
			subtitle = when {
				air != null -> TimeUtils.getFriendlyDate(context, air)
				left != null -> context.getString(R.string.episode_minutes_left, left)
				length != null -> context.getString(R.string.hero_runtime_minutes, length)
				// Keeps the place of the line, so all cards of the row are as high
				else -> ""
			},
			previewAlways = true,
		)
	}
}

internal fun BrowseContent.Item.rowItem(style: BrowseCardStyle) = BaseItemDtoBaseRowItem(
	item = item,
	preferParentThumb = style.preferParentThumb,
	staticHeight = style.staticHeight,
	selectAction = style.selectAction,
	preferSeriesPoster = style.showSeries,
	showParentTitle = style.showSeries,
)
