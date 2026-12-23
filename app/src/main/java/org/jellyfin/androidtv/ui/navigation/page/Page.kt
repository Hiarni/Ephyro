package org.jellyfin.androidtv.ui.navigation.page

import android.content.Context
import android.content.res.Resources
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import org.koin.core.annotation.KoinInternalApi
import org.koin.core.component.KoinComponent
import org.koin.core.parameter.ParametersDefinition
import org.koin.core.qualifier.Qualifier
import org.koin.viewmodel.resolveViewModel

/**
 * A page of the app: what it shows and what it does. It lives as long as it lies on the back stack and the activity is the same one;
 * what has to survive a new activity belongs into a view model of the page.
 *
 * Its lifecycle is at CREATED while another page covers it and follows the activity while it is on show.
 */
abstract class Page(protected val host: PageHost) : LifecycleOwner, KoinComponent {
	override val lifecycle: Lifecycle get() = host.lifecycle

	val activity: ComponentActivity get() = host.activity
	val context: Context get() = host.activity
	val resources: Resources get() = host.activity.resources

	/** Ends when the page is covered or left, for what must not go on after that. */
	val shown: LifecycleOwner get() = host.shown

	fun getString(@StringRes text: Int, vararg arguments: Any?): String = host.activity.getString(text, *arguments)

	/** Once, before anything is shown. The page before has let go of playback by then. */
	open fun onCreate() = Unit

	/** Right before the page is composed: the first time and when the page above it was left. */
	open fun onShow() = Unit
	open fun onStart() = Unit
	open fun onResume() = Unit
	open fun onPause() = Unit
	open fun onStop() = Unit

	/** The page is no longer composed, covered or left. */
	open fun onHide() = Unit
	open fun onDestroy() = Unit

	@Composable
	abstract fun Content()

	/** A view model of this page from Koin. */
	@OptIn(KoinInternalApi::class)
	protected inline fun <reified T : ViewModel> viewModel(
		qualifier: Qualifier? = null,
		noinline parameters: ParametersDefinition? = null,
	): Lazy<T> = lazy(LazyThreadSafetyMode.NONE) {
		resolveViewModel(
			vmClass = T::class,
			viewModelStore = pageViewModels.viewModelStore,
			extras = CreationExtras.Empty,
			qualifier = qualifier,
			scope = getKoin().scopeRegistry.rootScope,
			parameters = parameters,
		)
	}

	/** A view model of this page without dependencies. */
	protected inline fun <reified T : ViewModel> memory(): Lazy<T> = lazy(LazyThreadSafetyMode.NONE) {
		ViewModelProvider(pageViewModels.viewModelStore, ViewModelProvider.NewInstanceFactory())[T::class.java]
	}

	@PublishedApi
	internal val pageViewModels: ViewModelStoreOwner get() = host
}

/** A page without any logic of its own. */
class ComposePage(host: PageHost, private val content: @Composable () -> Unit) : Page(host) {
	@Composable
	override fun Content() = content()
}

/** What a [Page] lives in: the activity, its view models and its lifecycles. */
class PageHost internal constructor(
	val activity: ComponentActivity,
	override val viewModelStore: ViewModelStore,
	private val newLifecycle: (LifecycleOwner) -> LifecycleRegistry = { LifecycleRegistry(it) },
) : LifecycleOwner, ViewModelStoreOwner {
	internal val registry = newLifecycle(this)
	override val lifecycle: Lifecycle get() = registry

	internal var shownOwner = ShownOwner(newLifecycle)
		private set
	val shown: LifecycleOwner get() = shownOwner

	/** Every time the page is composed anew it gets a new one, an ended one does not start again. */
	internal fun renewShown() {
		shownOwner.end()
		shownOwner = ShownOwner(newLifecycle)
	}

	internal class ShownOwner(newLifecycle: (LifecycleOwner) -> LifecycleRegistry) : LifecycleOwner {
		val registry = newLifecycle(this).apply { currentState = Lifecycle.State.CREATED }
		override val lifecycle: Lifecycle get() = registry

		fun end() {
			registry.currentState = Lifecycle.State.DESTROYED
		}
	}
}
