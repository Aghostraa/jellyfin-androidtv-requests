package org.jellyfin.androidtv.ui.update

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import androidx.lifecycle.LifecycleCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jellyfin.androidtv.BuildConfig
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Checks the GitHub releases of [BuildConfig.UPDATE_REPOSITORY] and offers to install a newer signed APK.
 * Android only accepts the update when it is signed with the same key as the installed app.
 */
object AppUpdater {
	const val APK_ASSET_NAME = "jellyfin-requests.apk"
	private const val PREFS = "app-updates"
	private const val CHECK_INTERVAL_MS = 3L * 60 * 60 * 1000
	private const val SNOOZE_MS = 24L * 60 * 60 * 1000
	private const val MAX_APK_BYTES = 300L * 1024 * 1024

	private val json = Json { ignoreUnknownKeys = true }
	private val http = OkHttpClient.Builder()
		.connectTimeout(15, TimeUnit.SECONDS)
		.readTimeout(60, TimeUnit.SECONDS)
		.build()
	private var running: Job? = null

	@Serializable
	private data class GitHubRelease(
		@SerialName("tag_name") val tagName: String,
		val name: String? = null,
		val body: String? = null,
		val draft: Boolean = false,
		val prerelease: Boolean = false,
		val assets: List<GitHubAsset> = emptyList(),
	)

	@Serializable
	private data class GitHubAsset(
		val name: String,
		val size: Long = 0,
		@SerialName("browser_download_url") val downloadUrl: String,
	)

	data class Release(val versionName: String, val versionCode: Int, val apkUrl: String, val notes: String)

	private val enabled get() = BuildConfig.UPDATE_REPOSITORY.isNotBlank() && !BuildConfig.DEBUG

	/** Same scheme as buildSrc getVersionCode: MA.MI.PA-PR -> MAMIPAPR, pre-release number defaults to 99. */
	fun versionCode(versionName: String): Int? {
		val core = versionName.substringBefore('-')
		val parts = core.split('.').map { it.toIntOrNull() ?: return null }
		if (parts.size < 3) return null
		val build = if ('-' in versionName) versionName.substringAfter('-').substringAfter('.').toIntOrNull() else null
		return parts[0] * 1000000 + parts[1] * 10000 + parts[2] * 100 + (build ?: 99)
	}

	suspend fun latest(): Release? = withContext(Dispatchers.IO) {
		val request = Request.Builder()
			.url("https://api.github.com/repos/${BuildConfig.UPDATE_REPOSITORY}/releases/latest")
			.header("Accept", "application/vnd.github+json")
			.build()
		val release = http.newCall(request).execute().use { response ->
			if (response.code == 404) return@withContext null
			if (!response.isSuccessful) throw IOException("GitHub returned HTTP ${response.code}")
			json.decodeFromString<GitHubRelease>(response.body?.string().orEmpty())
		}
		if (release.draft || release.prerelease) return@withContext null
		val versionName = release.tagName.removePrefix("v")
		val code = versionCode(versionName) ?: return@withContext null
		if (code <= BuildConfig.VERSION_CODE) return@withContext null
		val asset = release.assets.firstOrNull { it.name == APK_ASSET_NAME } ?: return@withContext null
		val url = asset.downloadUrl.toHttpUrlOrNull()
		if (url == null || !url.isHttps || url.host != "github.com") return@withContext null
		Release(versionName, code, asset.downloadUrl, release.body.orEmpty().trim())
	}

	/** Called when the main screen resumes: checks at most every few hours and respects "Later". */
	fun checkInBackground(activity: Activity, scope: LifecycleCoroutineScope) {
		if (!enabled || running?.isActive == true) return
		val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
		val now = System.currentTimeMillis()
		if (now - prefs.getLong("last-check", 0) < CHECK_INTERVAL_MS) return
		running = scope.launch {
			try {
				val release = latest()
				prefs.edit().putLong("last-check", now).apply()
				if (release == null) return@launch
				val snoozed = prefs.getInt("snoozed-code", 0) == release.versionCode &&
					now - prefs.getLong("snoozed-at", 0) < SNOOZE_MS
				if (!snoozed && !activity.isFinishing) prompt(activity, scope, release)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Timber.w(e, "Update check failed")
			}
		}
	}

	/** Manual "Check for updates" action. */
	fun checkNow(activity: Activity, scope: LifecycleCoroutineScope) {
		if (!enabled) {
			Toast.makeText(activity, "Updates are disabled in this build.", Toast.LENGTH_LONG).show()
			return
		}
		scope.launch {
			try {
				val release = latest()
				if (release == null) Toast.makeText(activity, "This is the latest version (${BuildConfig.VERSION_NAME}).", Toast.LENGTH_LONG).show()
				else prompt(activity, scope, release)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Timber.w(e, "Update check failed")
				Toast.makeText(activity, "Could not check for updates.", Toast.LENGTH_LONG).show()
			}
		}
	}

	private fun prompt(activity: Activity, scope: LifecycleCoroutineScope, release: Release) {
		val notes = release.notes.take(600).ifBlank { "A new version is available." }
		AlertDialog.Builder(activity)
			.setTitle("Update available: ${release.versionName}")
			.setMessage("Installed: ${BuildConfig.VERSION_NAME}\n\n$notes")
			.setPositiveButton("Install") { _, _ -> install(activity, scope, release) }
			.setNegativeButton("Later") { _, _ ->
				activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
					.putInt("snoozed-code", release.versionCode)
					.putLong("snoozed-at", System.currentTimeMillis())
					.apply()
			}
			.show()
	}

	private fun install(activity: Activity, scope: LifecycleCoroutineScope, release: Release) {
		val progress = AlertDialog.Builder(activity)
			.setTitle("Downloading ${release.versionName}")
			.setMessage("Starting…")
			.setCancelable(false)
			.show()
		scope.launch {
			try {
				val file = download(activity, release) { percent ->
					activity.runOnUiThread { progress.setMessage("$percent%") }
				}
				progress.setMessage("Preparing installation…")
				withContext(Dispatchers.IO) { commit(activity, file) }
				progress.dismiss()
			} catch (e: CancellationException) {
				progress.dismiss()
				throw e
			} catch (e: Exception) {
				Timber.w(e, "Update download failed")
				progress.dismiss()
				Toast.makeText(activity, "The update could not be downloaded. Try again later.", Toast.LENGTH_LONG).show()
			}
		}
	}

	private suspend fun download(context: Context, release: Release, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
		val dir = File(context.cacheDir, "updates").apply { mkdirs() }
		dir.listFiles()?.forEach { it.delete() }
		val file = File(dir, "update.apk")
		http.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { response ->
			if (!response.isSuccessful) throw IOException("Download returned HTTP ${response.code}")
			val body = response.body ?: throw IOException("Empty download")
			val total = body.contentLength()
			if (total > MAX_APK_BYTES) throw IOException("Update is too large")
			body.byteStream().use { input ->
				file.outputStream().use { output ->
					val buffer = ByteArray(64 * 1024)
					var copied = 0L
					var lastPercent = -1
					while (isActive) {
						val read = input.read(buffer)
						if (read < 0) break
						copied += read
						if (copied > MAX_APK_BYTES) throw IOException("Update is too large")
						output.write(buffer, 0, read)
						if (total > 0) {
							val percent = (copied * 100 / total).toInt()
							if (percent != lastPercent) onProgress(percent).also { lastPercent = percent }
						}
					}
				}
			}
		}
		file
	}

	private fun commit(context: Context, file: File) {
		val installer = context.packageManager.packageInstaller
		val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
			setAppPackageName(context.packageName)
			setSize(file.length())
		}
		val sessionId = installer.createSession(params)
		installer.openSession(sessionId).use { session ->
			file.inputStream().use { input ->
				session.openWrite("base.apk", 0, file.length()).use { output ->
					input.copyTo(output)
					session.fsync(output)
				}
			}
			val flags = PendingIntent.FLAG_UPDATE_CURRENT or
				(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
			val intent = Intent(context, UpdateInstallReceiver::class.java)
			session.commit(PendingIntent.getBroadcast(context, sessionId, intent, flags).intentSender)
		}
	}
}

/** Receives PackageInstaller results and shows the system confirmation screen. */
class UpdateInstallReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
			PackageInstaller.STATUS_PENDING_USER_ACTION -> {
				@Suppress("DEPRECATION")
				val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
					intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
				} else {
					intent.getParcelableExtra(Intent.EXTRA_INTENT)
				}
				confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
			}

			PackageInstaller.STATUS_SUCCESS -> Unit
			else -> {
				val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
				Timber.w("Update install failed: $status $message")
				Toast.makeText(context, "Update not installed. ${message.orEmpty()}".trim(), Toast.LENGTH_LONG).show()
			}
		}
	}
}
