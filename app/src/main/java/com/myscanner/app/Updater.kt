package com.myscanner.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.flow.MutableSharedFlow

/** Keeps the app up to date from the project's GitHub release page. */
class Updater(private val context: Context) {
    private val packages = context.packageManager

    val currentVersion: Long = packages.getPackageInfo(context.packageName, 0).longVersionCode

    /** Android 12 and newer let an app update itself once the user has allowed it. */
    val canEverUpdateAlone = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun canUpdateAlone(): Boolean = canEverUpdateAlone && packages.canRequestPackageInstalls()

    /** True on Wi-Fi and similar, so updates never use up mobile data on their own. */
    fun onFreeNetwork(): Boolean =
        !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    fun wasJustUpdated(): Boolean {
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        val before = prefs.getLong("version", currentVersion)
        prefs.edit { putLong("version", currentVersion) }
        return currentVersion > before
    }

    /** The newest published version number. */
    fun newestVersion(): Long = open("version.txt").use { parseVersion(it.readBytes().decodeToString()) }

    /** Downloads and checks the update, and hands it to Android. Nothing is installed until [commit]. */
    fun prepare(): Int {
        val apk = File(context.cacheDir, "update.apk")
        try {
            open("tab-scanner.apk").use { input -> apk.outputStream().use { input.copyTo(it) } }
            check(apk)

            val installer = packages.packageInstaller
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("app", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
            }
            return id
        } finally {
            apk.delete()
        }
    }

    /** Installs a prepared update. Android closes the app while it is replaced. */
    fun commit(sessionId: Int) {
        // Android fills in the result, so this intent has to be mutable. It only reaches our own receiver.
        val result = PendingIntent.getBroadcast(
            context,
            sessionId,
            Intent(context, UpdateReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
        )
        packages.packageInstaller.openSession(sessionId).use { it.commit(result.intentSender) }
    }

    private fun check(apk: File) {
        val update = packages.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        if (update == null || update.packageName != context.packageName || update.longVersionCode <= currentVersion) {
            throw UserMessageException("The download was not a newer version of this app.")
        }
        // Android refuses an update with another key as well. This gives a clear message first.
        val installed = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signers = signersOf(update)
        if (signers.isNotEmpty() && signers != signersOf(installed)) {
            throw UserMessageException("The download is not signed by the maker of this app, so it was removed.")
        }
    }

    private fun signersOf(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()

    private fun open(name: String): InputStream {
        val connection = URL("$RELEASE/$name").openConnection() as HttpsURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        val code = connection.responseCode
        if (code != 200) {
            connection.disconnect()
            throw IOException("GitHub answered with code $code.")
        }
        return connection.inputStream
    }

    companion object {
        private const val RELEASE =
            "https://github.com/farhanazizumrani111-commits/tab-scanner-folder/releases/download/latest"

        fun parseVersion(text: String): Long =
            text.trim().toLongOrNull() ?: throw IOException("The version number could not be read.")
    }
}

object UpdateMessages {
    val flow = MutableSharedFlow<String>(extraBufferCapacity = 4)
}

/** Android reports here how an update went. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm != null) {
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateMessages.flow.tryEmit("The update was cancelled.")
            else -> UpdateMessages.flow.tryEmit("The update could not be installed.")
        }
    }
}
