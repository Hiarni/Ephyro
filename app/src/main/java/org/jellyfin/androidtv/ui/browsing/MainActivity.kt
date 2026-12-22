package org.jellyfin.androidtv.ui.browsing

import androidx.preference.PreferenceManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.background.AppBackground
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProvideLocalInteractionTracker
import org.jellyfin.androidtv.ui.composable.compat.AppNavigationHost
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.screensaver.InAppScreensaver
import org.jellyfin.androidtv.ui.settings.compat.MainActivitySettings
import org.jellyfin.androidtv.ui.startup.StartupActivity
import org.jellyfin.androidtv.update.Updater
import org.jellyfin.androidtv.util.UiScale
import org.jellyfin.androidtv.util.applyTheme
import org.jellyfin.androidtv.util.perf.FrameRecorder
import org.jellyfin.androidtv.util.perf.JumpTrace
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import timber.log.Timber
import java.io.FileDescriptor
import java.io.PrintWriter

class MainActivity : FragmentActivity() {
	override fun attachBaseContext(newBase: Context) = super.attachBaseContext(UiScale.wrap(newBase))

	private val navigationRepository by inject<NavigationRepository>()
	private val sessionRepository by inject<SessionRepository>()
	private val userRepository by inject<UserRepository>()
	private val interactionTrackerViewModel by viewModel<InteractionTrackerViewModel>()
	private val workManager by inject<WorkManager>()
	private val userPreferences by inject<UserPreferences>()

	override fun onCreate(savedInstanceState: Bundle?) {
		applyTheme()

		super.onCreate(savedInstanceState)

		if (!validateAuthentication()) return

		interactionTrackerViewModel.keepScreenOn.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
			.onEach { keepScreenOn ->
				if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
				else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
			}.launchIn(lifecycleScope)

		if (savedInstanceState == null && navigationRepository.canGoBack) navigationRepository.reset(clearHistory = true)

		navigationRepository.currentAction
			.flowWithLifecycle(lifecycle, Lifecycle.State.STARTED)
			.onEach {
				interactionTrackerViewModel.notifyInteraction(canCancel = false, userInitiated = false)
			}.launchIn(lifecycleScope)

		setContent {
			JellyfinTheme {
				ProvideLocalInteractionTracker(
					interactionTracker = { interactionTrackerViewModel.notifyInteraction(false, userInitiated = true) }
				) {
					AppBackground()
					AppNavigationHost(
						navigationRepository = navigationRepository,
					)
					InAppScreensaver()
					MainActivitySettings()
				}
			}
		}
	}

	override fun onResume() {
		super.onResume()

		if (!validateAuthentication()) return

		applyTheme()

		interactionTrackerViewModel.activityPaused = false

		checkForUpdate()
	}

	// Looks for a new Ephyro release at most every few hours and tells about it once per version
	private fun checkForUpdate() {
		if (!Updater.supported) return
		Updater.restore(this)
		Updater.cleanup(this)
		lifecycleScope.launch {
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

		workManager.enqueue(OneTimeWorkRequestBuilder<LeanbackChannelWorker>().build())

		lifecycleScope.launch(Dispatchers.IO) {
			Timber.i("MainActivity stopped")
			sessionRepository.restoreSession(destroyOnly = true)
		}
	}

	// Forward key events to fragments

	private fun Fragment.onKeyEvent(keyCode: Int, event: KeyEvent?): Boolean {
		var result = childFragmentManager.fragments.any { it.onKeyEvent(keyCode, event) }
		if (!result && this is View.OnKeyListener) result = onKey(currentFocus, keyCode, event)
		return result
	}

	private fun onKeyEvent(keyCode: Int, event: KeyEvent?): Boolean = supportFragmentManager.fragments
		.any { it.onKeyEvent(keyCode, event) }

	override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
		onKeyEvent(keyCode, event) || super.onKeyDown(keyCode, event)

	override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean =
		onKeyEvent(keyCode, event) || super.onKeyUp(keyCode, event)

	override fun onKeyLongPress(keyCode: Int, event: KeyEvent?): Boolean =
		onKeyEvent(keyCode, event) || super.onKeyUp(keyCode, event)

	// Measuring scrolling on a real TV: adb shell dumpsys activity <this activity> ephyro-frames start|stop
	// Switching rebuilt screens on and off there: ... ephyro-dev library on|off (on is the default, off the leanback grid)
	// The times of the latest jump of the letter bar, the background loading and the header details: ... ephyro-dev jumptrace
	override fun dump(prefix: String, fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
		when (args?.firstOrNull()) {
			"ephyro-frames" -> FrameRecorder.command(this, args.getOrNull(1), writer)
			"ephyro-dev" -> developerSwitch(args.getOrNull(1), args.getOrNull(2), writer)
			else -> super.dump(prefix, fd, writer, args)
		}
	}

	private fun developerSwitch(name: String?, value: String?, writer: PrintWriter) {
		if (name == "jumptrace") return JumpTrace.print(writer)
		val preference = when (name) {
			"library" -> UserPreferences.composeLibraryEnabled
			"home" -> UserPreferences.composeHomeEnabled
			else -> null
		}
		if (preference == null || (value != "on" && value != "off")) {
			writer.println("usage: ephyro-dev library|home on|off, ephyro-dev jumptrace")
			writer.println("  library on: Compose library grid (default), off: leanback library grid")
			writer.println("  home on: Compose home rows, off: leanback home rows (default)")
			writer.println("  jumptrace: times of the latest jump of the letter bar (key, target, requests, focus),")
			writer.println("    of the background loading of the open library and of the media details of its header")
			return
		}
		// Written at once (commit): the measuring script restarts the app right after switching
		PreferenceManager.getDefaultSharedPreferences(this).edit().putBoolean(preference.key, value == "on").commit()
		writer.println("$name ${if (userPreferences[preference]) "on" else "off"}")
	}
}
