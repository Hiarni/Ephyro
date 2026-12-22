package org.jellyfin.androidtv.ui.presentation

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.RowPresenter
import androidx.leanback.widget.VerticalGridView
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.Utils
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

open class CustomListRowPresenter @JvmOverloads constructor(
	private val topPadding: Int? = null
) : ListRowPresenter(), KoinComponent {
	private val userPreferences by inject<UserPreferences>()

	init {
		headerPresenter = CustomRowHeaderPresenter()
		// The card clips its own corners, a second rounded clip around every card costs a lot of GPU time
		enableChildRoundedCorners(false)
	}

	override fun isUsingDefaultShadow() = false

	// Rows are never dimmed (see onSelectLevelChanged): without the dim overlay Leanback no longer wraps every card in a
	// container of its own, which clipped the focus frame's glow to the card's bounds and cost a view per card
	override fun isUsingDefaultListSelectEffect() = false

	override fun onSelectLevelChanged(holder: RowPresenter.ViewHolder) = Unit

	override fun createRowViewHolder(parent: ViewGroup): RowPresenter.ViewHolder {
		val holder = super.createRowViewHolder(parent)
		// A focused card is drawn larger than its slot: never cut it off at the edge of the row
		(holder as? ListRowPresenter.ViewHolder)?.gridView?.apply {
			clipToPadding = false
			clipChildren = false
			// Gap between covers, as chosen under Personalization
			setHorizontalSpacing(Utils.convertDpToPixel(parent.context, userPreferences[UserPreferences.coverSpacing].coerceAtLeast(0)))
		}
		// Nor at the edge of the row or by the list of rows: the zoom and the glow of the focus frame reach past them
		(holder.view as? ViewGroup)?.clipChildren = false
		holder.view?.addOnAttachStateChangeListener(UnclipRowParents)
		return holder
	}

	/** Lets the row draw past its bounds, up to the list of rows, which the rows' own container still clips. */
	private object UnclipRowParents : View.OnAttachStateChangeListener {
		private const val MAX_DEPTH = 3

		// Only on the way to the list of rows (row container, list): a row placed elsewhere leaves its parents alone
		override fun onViewAttachedToWindow(view: View) {
			var group = view.parent as? ViewGroup
			var depth = 0
			while (group != null && group !is VerticalGridView) {
				if (++depth >= MAX_DEPTH) return
				group = group.parent as? ViewGroup
			}
			if (group == null) return
			var current: ViewGroup? = view.parent as? ViewGroup
			while (current != null) {
				current.clipChildren = false
				if (current === group) return
				current = current.parent as? ViewGroup
			}
		}

		override fun onViewDetachedFromWindow(view: View) = Unit
	}

	override fun onBindRowViewHolder(holder: RowPresenter.ViewHolder, item: Any) {
		super.onBindRowViewHolder(holder, item)

		val view = holder.view?.parent as? View ?: return
		if (topPadding != null) view.setPadding(view.paddingLeft, topPadding, view.paddingRight, view.paddingBottom)

		// Hide header view when the item doesn't have one
		holder.headerViewHolder.view.isVisible = !(item is ListRow && item.headerItem == null)
	}
}
