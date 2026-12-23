package org.jellyfin.androidtv.ui.home

import android.graphics.ComposeShader
import android.graphics.PorterDuff
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import kotlinx.coroutines.flow.Flow
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus

// Background colour of the app (colorGrey975) at 92 %, so text stays readable on bright backdrops
private val HeroScrim = Color(0xEB0A0E1C)

/** What stands around the home rows: the darkened backdrop, the toolbar and the header of the selected item. */
@Composable
fun HomeFrame(
	/** The selected item, once the selection rests. */
	items: Flow<BaseRowItem?>,
	onReload: () -> Unit,
	toolbarFocus: ToolbarFocus = remember { ToolbarFocus() },
	/** There are no rows (yet). */
	waiting: () -> Boolean = { false },
	rows: @Composable () -> Unit,
) {
	// Darken the backdrop towards the left and the bottom: it shows sharp at the top right behind the header
	// Both gradients in one pass over the screen: every full-screen layer costs the weak TV graphics chip a lot
	Box(
		modifier = Modifier
			.fillMaxSize()
			.drawWithCache {
				val left = LinearGradientShader(
					from = Offset.Zero,
					to = Offset(size.width, 0f),
					colors = listOf(HeroScrim, Color.Transparent, Color.Transparent),
					colorStops = listOf(0f, 0.6f, 1f),
				)
				val bottom = LinearGradientShader(
					from = Offset.Zero,
					to = Offset(0f, size.height),
					colors = listOf(Color.Transparent, Color.Transparent, HeroScrim, HeroScrim),
					colorStops = listOf(0f, 0.3f, 0.6f, 1f),
				)
				// The graphics chip combines two gradients in one pass only from Android 9 on
				val scrims = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) listOf(ShaderBrush(bottom), ShaderBrush(left))
				else listOf(ShaderBrush(ComposeShader(bottom, left, PorterDuff.Mode.SRC_OVER)))
				onDrawBehind { scrims.forEach { drawRect(it) } }
			}
	)

	Column {
		Box(modifier = remember(toolbarFocus) { toolbarFocus.modifier(waiting) }) {
			MainToolbar(
				activeButton = MainToolbarActiveButton.Home,
				onActiveButtonClicked = onReload,
				activeButtonFocus = toolbarFocus.activeButton,
			)
		}

		HomeHeroHost(items)
		rows()
	}
}

// Collected in here, so a new selection redraws only the header and not the toolbar above it
@Composable
private fun HomeHeroHost(items: Flow<BaseRowItem?>) {
	val item by items.collectAsState(null)
	HomeHero(item = item)
}
