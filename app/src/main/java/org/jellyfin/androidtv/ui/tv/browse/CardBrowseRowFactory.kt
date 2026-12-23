package org.jellyfin.androidtv.ui.tv.browse

import android.content.Context
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseItemPersonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ChapterItemInfoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.SeriesTimerInfoDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.sdk.api.client.ApiClient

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
		)
		return when (content) {
			is BrowseContent.Item -> content.rowItem(style).let { RowEntry(it, cards.create(it, list, key)) }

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
}

internal fun BrowseContent.Item.rowItem(style: BrowseCardStyle) = BaseItemDtoBaseRowItem(
	item = item,
	preferParentThumb = style.preferParentThumb,
	staticHeight = style.staticHeight,
	selectAction = style.selectAction,
	preferSeriesPoster = style.showSeries,
	showParentTitle = style.showSeries,
)
