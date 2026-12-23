package org.jellyfin.androidtv.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.jellyfin.androidtv.BuildConfig
import timber.log.Timber

/**
 * Has the system compile the whole app ahead of time ("speed"), once after each installation: Android throws the
 * compiled code away with every update and interprets the app until a nightly job gets to it, which slow sticks show.
 *
 * It is the command one would send with adb. Android 7 to 11 (Fire OS 6 to 8) let an app ask for it itself; older ones
 * compile everything while installing, newer ones only take it from adb.
 */
object SpeedCompile {
	private const val PREFS = "ephyro_speed_compile"
	private const val KEY_DONE = "done_for"
	private const val WORK = "SpeedCompile"

	fun supported(sdk: Int, debug: Boolean): Boolean = !debug && sdk in Build.VERSION_CODES.N..Build.VERSION_CODES.R

	fun command(packageName: String): List<String> =
		listOf("/system/bin/cmd", "package", "compile", "-m", "speed", "-f", packageName)

	/** The command ends with 0 even when it failed, only its answer tells. */
	fun succeeded(output: String): Boolean = output.lineSequence().any { it.trim() == "Success" }

	/** Compiles in the background, unless this installation was already. */
	fun enqueueIfDue(context: Context) {
		if (!supported(Build.VERSION.SDK_INT, BuildConfig.DEBUG) || done(context) == installedAt(context)) return
		WorkManager.getInstance(context)
			.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SpeedCompileWorker>().build())
	}

	/** Runs the command, up to a minute on a stick. A refusal is not tried again before the next installation. */
	internal suspend fun run(context: Context) {
		val installation = installedAt(context)
		if (done(context) == installation) return
		val output = try {
			runInterruptible(Dispatchers.IO) { execute(command(context.packageName)) }
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Speed compile could not be started")
			""
		}
		Timber.i("Speed compile %s", if (succeeded(output)) "done" else "refused: ${output.trim()}")
		prefs(context).edit { putLong(KEY_DONE, installation) }
	}

	private fun execute(command: List<String>): String {
		val process = ProcessBuilder(command).redirectErrorStream(true).start()
		return try {
			process.outputStream.close()
			process.inputStream.bufferedReader().use { it.readText() }.also { process.waitFor() }
		} finally {
			process.destroy()
		}
	}

	// Not the version: installed again, the same one has to be compiled again
	private fun installedAt(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime

	private fun done(context: Context) = prefs(context).getLong(KEY_DONE, 0)

	private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class SpeedCompileWorker(
	private val context: Context,
	workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {
	override suspend fun doWork(): Result {
		SpeedCompile.run(context)
		return Result.success()
	}
}

/** Ephyro was updated: compile it right away, before it is opened again. */
class PackageReplacedReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) SpeedCompile.enqueueIfDue(context)
	}
}
