package org.jellyfin.androidtv.ui.navigation.page

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.koin.compose.koinInject

private const val FADE_MS = 250

/** Shows the page on top of [stack]. */
@Composable
fun PageDisplay(stack: PageStack, onBack: () -> Unit) {
	val pages = stack.pages
	if (pages.isEmpty()) return

	val motionSettings = koinInject<MotionSettings>()
	fun transition(): ContentTransform =
		if (motionSettings.motion.value.transitions) fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS))
		else EnterTransition.None togetherWith ExitTransition.None

	NavDisplay(
		backStack = pages,
		onBack = onBack,
		modifier = Modifier.fillMaxSize(),
		entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
		transitionSpec = { transition() },
		popTransitionSpec = { transition() },
		predictivePopTransitionSpec = { transition() },
		entryProvider = { page -> NavEntry(page, contentKey = page.id) { StackedPageContent(it) } },
	)
}

@Composable
private fun StackedPageContent(stacked: PageStack.StackedPage) {
	val page = stacked.page ?: return

	CompositionLocalProvider(
		LocalLifecycleOwner provides stacked.host.shown,
		LocalViewModelStoreOwner provides stacked.host,
	) {
		// While it fades out it may still hold the focus: a second press must not open something from it
		Box(modifier = Modifier.fillMaxSize().onPreviewKeyEvent { !stacked.isOnShow }) {
			page.Content()
		}
	}

	DisposableEffect(stacked) {
		stacked.onComposed()
		onDispose { stacked.onDisposed() }
	}
}
