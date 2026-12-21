package org.jellyfin.androidtv.ui.presentation

import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.leanback.widget.RowPresenter
import org.jellyfin.androidtv.ui.DetailRowView
import org.jellyfin.androidtv.ui.itemdetail.MyDetailsOverviewRow
import org.jellyfin.androidtv.util.InfoLayoutHelper
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.sdk.model.api.BaseItemKind

class MyDetailsOverviewRowPresenter(
	private val markdownRenderer: MarkdownRenderer,
) : RowPresenter() {
	class ViewHolder(
		private val detailRowView: DetailRowView,
		private val markdownRenderer: MarkdownRenderer,
	) : RowPresenter.ViewHolder(detailRowView) {
		private val binding get() = detailRowView.binding

		private var row: MyDetailsOverviewRow? = null

		fun setItem(row: MyDetailsOverviewRow) {
			this.row = row
			setTitle(row.item.name)

			InfoLayoutHelper.addInfoRow(view.context, row.item, row.item.mediaSources?.getOrNull(row.selectedMediaSourceIndex), binding.fdMainInfoRow, false)
			binding.fdGenreRow.text = row.item.genres?.joinToString(" · ")
			binding.fdGenreRow.isVisible = !row.item.genres.isNullOrEmpty()
			updateFacts()

			// A logo replaces the title text, any other image is a poster on the right
			if (row.imageIsLogo && row.imageDrawable != null) {
				binding.logoImage.isVisible = true
				binding.logoImage.load(row.imageDrawable, null, null, 1.0, 0)
				binding.fdTitle.isVisible = false
				binding.mainImage.isVisible = false
			} else {
				binding.logoImage.isVisible = false
				binding.fdTitle.isVisible = true
				binding.mainImage.isVisible = row.imageDrawable != null
				binding.mainImage.load(row.imageDrawable, null, null, 1.0, 0)
			}

			setSummary(row.summary)

			if (row.item.type == BaseItemKind.PERSON) {
				binding.fdSummaryText.maxLines = 9
				binding.fdGenreRow.isVisible = false
			}

			binding.fdButtonRow.removeAllViews()
			for (button in row.actions) {
				val parent = button.parent
				if (parent is ViewGroup) parent.removeView(button)

				binding.fdButtonRow.addView(button)
			}
		}

		// "Director Paul Weitz · Ends 16:55" in one line
		private fun updateFacts() {
			// The running time is already in the info row above
			val facts = listOfNotNull(row?.infoItem1, row?.infoItem3)
				.filter { it.value.isNotBlank() }
				.joinToString(" · ") { if (it.label.isBlank()) it.value else "${it.label} ${it.value}" }
			binding.fdFactsRow.text = facts
			binding.fdFactsRow.isVisible = facts.isNotEmpty()
		}

		fun setTitle(title: String?) {
			binding.fdTitle.text = title
		}

		fun setSummary(summary: String?) {
			binding.fdSummaryText.text = summary?.let { markdownRenderer.toMarkdownSpanned(it) }
		}

		fun setInfoValue3(text: String?) {
			val current = row ?: return
			current.infoItem3 = current.infoItem3?.copy(value = text.orEmpty())
			updateFacts()
		}
	}

	var viewHolder: ViewHolder? = null
		private set

	init {
		syncActivatePolicy = SYNC_ACTIVATED_CUSTOM
	}

	override fun createRowViewHolder(parent: ViewGroup): ViewHolder {
		val view = DetailRowView(parent.context)
		viewHolder = ViewHolder(view, markdownRenderer)
		return viewHolder!!
	}

	override fun onBindRowViewHolder(viewHolder: RowPresenter.ViewHolder, item: Any) {
		super.onBindRowViewHolder(viewHolder, item)
		if (item !is MyDetailsOverviewRow) return
		if (viewHolder !is ViewHolder) return

		viewHolder.setItem(item)
	}

	override fun onSelectLevelChanged(holder: RowPresenter.ViewHolder) = Unit
}
