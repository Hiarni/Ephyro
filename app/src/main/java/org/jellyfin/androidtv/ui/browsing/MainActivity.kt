package org.jellyfin.androidtv.ui.browsing

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.background.AppBackground
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProvideLocalInteractionTracker
import org.jellyfin.androidtv.ui.base.colorScheme
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.page.PageDisplay
import org.jellyfin.androidtv.ui.navigation.page.PageStack
import org.jellyfin.androidtv.ui.navigation.page.PageStores
import org.jellyfin.androidtv.ui.playback.OpenVideoPlayers
import org.jellyfin.androidtv.ui.screensaver.InAppScreensaver
import org.jellyfin.androidtv.ui.settings.compat.MainActivitySettings
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.startup.StartupActivity
import org.jellyfin.androidtv.update.SpeedCompile
import org.jellyfin.androidtv.update.Updater
import org.jellyfin.androidtv.util.UiScale
import org.jellyfin.androidtv.util.WifiAwake
import org.jellyfin.androidtv.wake.ServerWaker
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

/** The screen comes first. */
private val ACCESS_CHECK_DELAY = 2.seconds
private val UPDATE_QUESTION_DELAY = 1.seconds

class MainActivity : ComponentActivity() {
	override fun attachBaseContext(newBase: Context) = super.attachBaseContext(UiScale.wrap(newBase))

	private val navigationRepository by inject<NavigationRepository>()
	private val serverRepository by inject<ServerRepository>()
	private val serverWaker by inject<ServerWaker>()
	private val sessionRepository by inject<SessionRepository>()
	private val userRepository by inject<UserRepository>()
	private val interactionTrackerViewModel by viewModel<InteractionTrackerViewModel>()
	private val workManager by inject<WorkManager>()
	private val userPreferences by inject<UserPreferences>()
	private val openVideoPlayers by inject<OpenVideoPlayers>()
	private val settingsViewModel by viewModel<SettingsViewModel>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)

		if (!validateAuthentication()) return

		lifecycle.addObserver(WifiAwake(this))

		interactionTrackerViewModel.keepScreenOn.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
			.onEach { keepScreenOn ->
				if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
				else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
			}.launchIn(lifecycleScope)

		// An update got ready behind another app or a video: the system asks once both are gone
		lifecycleScope.launch {
			openVideoPlayers.watchingChanges.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED).collectLatest { watching ->
				if (watching) return@collectLatest
				// One page follows the other, between them there is none for a moment
				delay(UPDATE_QUESTION_DELAY)
				// Left meanwhile: the next return asks
				if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) Updater.ask(this@MainActivity)
			}
		}

		if (savedInstanceState == null && navigationRepository.canGoBack) navigationRepository.reset()

		val pageStores by viewModels<PageStores>()
		val pages = PageStack(this, pageStores)
		navigationRepository.backStack
			// Asked to play while the app is in the background: the player opens once it is back
			.flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
			.onEach { backStack ->
				interactionTrackerViewModel.notifyInteraction(canCancel = false, userInitiated = false)
				pages.update(backStack)
			}.launchIn(lifecycleScope)

		setContent {
			JellyfinTheme(colorScheme = colorScheme()) {
				ProvideLocalInteractionTracker(
					interactionTracker = { interactionTrackerViewModel.notifyInteraction(false, userInitiated = true) }
				) {
					AppBackground()
					PageDisplay(pages, onBack = navigationRepository::goBack)
					InAppScreensaver()
					MainActivitySettings()
				}
			}
		}
	}

	private var nudgeJob: Job? = null
	private var accessJob: Job? = null

	/** Who used this last: it may be opened again for another user. */
	private var session: Session? = null

	/** Opened once more, maybe by another user: at the page it was opened for. */
	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		settingsViewModel.hide()
	}

	override fun onStart() {
		super.onStart()

		// Back after a while: the server may have gone to sleep
		nudgeJob?.cancel()
		nudgeJob = serverRepository.currentServer.value?.let { server -> lifecycleScope.launch { serverWaker.nudge(server) } }

		// The access may have been taken back on the server meanwhile: nothing would load anymore
		accessJob?.cancel()
		accessJob = lifecycleScope.launch {
			delay(ACCESS_CHECK_DELAY)
			if (!openVideoPlayers.any && sessionRepository.endIfRevoked()) validateAuthentication()
		}
	}

	override fun onResume() {
		super.onResume()

		if (!validateAuthentication()) return
		session = sessionRepository.currentSession.value

		interactionTrackerViewModel.activityPaused = false

		checkForUpdate()
	}

	// Looks for a new Ephyro release at most every few hours and tells about it once per version
	private fun checkForUpdate() {
		if (!Updater.supported) return
		Updater.restore(this)
		Updater.cleanup(this)
		lifecycleScope.launch {
			Updater.awaitStale()
			if (Updater.dueForCheck(this@MainActivity)) Updater.check(this@MainActivity)
			val version = Updater.takeAnnouncement(this@MainActivity) ?: return@launch
			Toast.makeText(this@MainActivity, getString(R.string.update_toast, version), Toast.LENGTH_LONG).show()
		}
	}

	private fun validateAuthentication(): Boolean {
		if (sessionRepository.currentSession.value == null || userRepository.currentUser.value == null) {
			Timber.w("Activity ${this::class.qualifiedName} started without a session, bouncing to StartupActivity")
			startActivity(Intent(this, StartupActivity::class.java))
			finish()
			return false
		}

		return true
	}

	override fun onPause() {
		super.onPause()

		interactionTrackerViewModel.activityPaused = true
	}

	override fun onStop() {
		super.onStop()
		nudgeJob?.cancel()
		accessJob?.cancel()

		if (LeanbackChannelWorker.isWanted(this, userPreferences)) LeanbackChannelWorker.update(workManager)

		// Only made anew (another size or language): the user is still here
		if (isChangingConfigurations) return

		// An external player took over: its user comes back to where they were
		if (openVideoPlayers.external) return

		SpeedCompile.enqueueIfDue(this)

		val left = session
		// Not in the scope of the activity: closed with back it ends right now, and the session would stay open
		ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO) {
			// Stopped late, somebody else may be signed in by now
			if (left != null && sessionRepository.currentSession.value !== left) return@launch
			Timber.i("MainActivity stopped")
			sessionRepository.restoreSession(destroyOnly = true)
		}
	}
}
