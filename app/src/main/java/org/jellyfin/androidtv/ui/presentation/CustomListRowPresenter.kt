package org.jellyfin.androidtv.ui.presentation

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.RowPresenter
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
		return holder
	}

	override fun onBindRowViewHolder(holder: RowPresenter.ViewHolder, item: Any) {
		super.onBindRowViewHolder(holder, item)

		val view = holder.view?.parent as? View ?: return
		if (topPadding != null) view.setPadding(view.paddingLeft, topPadding, view.paddingRight, view.paddingBottom)

		// Hide header view when the item doesn't have one
		holder.headerViewHolder.view.isVisible = !(item is ListRow && item.headerItem == null)
	}
}
