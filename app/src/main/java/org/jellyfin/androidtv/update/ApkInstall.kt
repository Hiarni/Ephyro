package org.jellyfin.androidtv.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.IntentCompat
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.Ephyro
import org.jellyfin.androidtv.R
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Downloading a package and handing it to the system's package installer. */
internal object ApkInstall {
	/** The session handed over last. The system answers for an abandoned one too, that says nothing about this. */
	@Volatile
	private var session: Int? = null

	fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
		connectTimeout = 10_000
		readTimeout = 20_000
		instanceFollowRedirects = true
		setRequestProperty("User-Agent", "${Ephyro.NAME}/${BuildConfig.VERSION_NAME}")
	}

	// Reports progress only on every new percent, the screen would redraw for every block otherwise
	fun download(url: String, size: Long, file: File, onProgress: (Float) -> Unit) {
		val c = open(url)
		try {
			if (c.responseCode == HttpURLConnection.HTTP_NOT_FOUND) throw ReleaseGone()
			check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
			val total = if (size > 0) size else c.contentLength.toLong()
			var done = 0L
			var shown = -1
			c.inputStream.use { input ->
				file.outputStream().use { out ->
					val buf = ByteArray(64 * 1024)
					while (true) {
						val n = input.read(buf)
						if (n < 0) break
						out.write(buf, 0, n)
						done += n
						val pct = if (total > 0) (done * 100 / total).toInt() else 0
						if (pct != shown) {
							shown = pct
							onProgress(pct / 100f)
						}
					}
				}
			}
			check(size <= 0 || file.length() == size) { "size" }
		} catch (e: Exception) {
			file.delete()
			throw e
		} finally {
			c.disconnect()
		}
	}

	/** Writes the package into an installer session. On errors the session is dropped. */
	fun commit(context: Context, file: File, pkg: String, status: Intent) {
		val installer = context.packageManager.packageInstaller
		// Before the old one is gone, its answer comes while this one is made
		session = NO_SESSION
		installer.mySessions.filter { it.appPackageName == pkg }.forEach { runCatching { installer.abandonSession(it.sessionId) } }
		val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(pkg) }
		val id = installer.createSession(params)
		ApkInstall.session = id
		try {
			installer.openSession(id).use { session ->
				session.openWrite("base.apk", 0, file.length()).use { out ->
					file.inputStream().use { it.copyTo(out) }
					session.fsync(out)
				}
				// Mutable, so the system can fill in the status and the confirmation prompt
				val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
				val pending = PendingIntent.getBroadcast(context, id, status.setPackage(context.packageName), flags)
				session.commit(pending.intentSender)
			}
		} catch (e: Exception) {
			runCatching { installer.abandonSession(id) }
			throw e
		}
	}

	/** [onQuestion] gets the system's confirmation when it asks for one, [onFail] what to tell. */
	fun onStatus(intent: Intent, onQuestion: (Intent) -> Unit, onFail: (message: Int) -> Unit) {
		if (isOutdated(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, NO_SESSION), session)) return
		when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
			PackageInstaller.STATUS_PENDING_USER_ACTION -> {
				val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return onFail(failureMessage(status))
				onQuestion(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
			}

			PackageInstaller.STATUS_SUCCESS -> Unit
			else -> {
				Timber.w("Update failed with status %d: %s", status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
				onFail(failureMessage(status))
			}
		}
	}
}

/** The package is not there anymore. */
internal class ReleaseGone : IOException("HTTP 404")

/** What to tell about an installation that ended with [status]. */
@StringRes
internal fun failureMessage(status: Int): Int = when (status) {
	PackageInstaller.STATUS_FAILURE_ABORTED -> R.string.update_error_aborted
	PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.update_error_storage
	else -> R.string.update_error_install
}

private const val NO_SESSION = -1

/** Whether an answer for the session [answered] is about one before the [current] one, which is null after a restart of the app. */
internal fun isOutdated(answered: Int, current: Int?) = answered != NO_SESSION && current != null && answered != current
