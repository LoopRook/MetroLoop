/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Debug-only hooks that run one Automix analysis without any UI (task A5).
 *
 * A backgrounded app is frozen by Android within seconds, so run analyses through the foreground service:
 *
 * adb shell am start-foreground-service -n com.metroloop.music.debug/com.metrolist.android.playback.automix.AutomixDebugService \
 *   --es uri "content://..." --ei dur 240 --ei repeat 3
 *
 * Extras: `doc` (a document id under the configured download folder), `uri` (a content: or file: URI), or `url` (an
 * http(s) stream; add `--el size <bytes>`); `id` (cache key, default "debug"); `dur` (seconds, default 0); `repeat`
 * (default 1); `prio` (thread priority, default 10); `pipe` (decode on a second thread, default true); `unknownlen` and
 * `remote` (booleans) make a content: URI act as one with no reported length, or as one from a cloud provider. An analysis
 * ignores the Automix switch, never reads the analysis cache, writes it only with `cache` (a boolean, default false), and logs on
 * tag MetroLoopAutomix.
 *
 * The broadcast receiver (`am broadcast -n .../AutomixDebugReceiver`) takes the same extras but does not keep the
 * process alive. It also accepts `list` (a document id; logs its children) and `setting` (a boolean that sets the
 * Automix switch).
 */

package com.metrolist.android.playback.automix

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.provider.DocumentsContract
import androidx.core.net.toUri
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext
import timber.log.Timber

private val debugScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

class AutomixDebugReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val app = context.applicationContext
        debugScope.launch {
            runCatching {
                if (intent.hasExtra("setting")) {
                    Settings.shared.metroLoopAutomix = intent.getBooleanExtra("setting", false)
                    Timber.tag(AutomixAnalysisScheduler.TAG).i("automix setting = %s", Settings.shared.metroLoopAutomix)
                } else if (intent.hasExtra("list")) {
                    listDocuments(app, checkNotNull(intent.getStringExtra("list")))
                } else {
                    runDebugAnalysis(intent)
                }
            }.onFailure { Timber.tag(AutomixAnalysisScheduler.TAG).w(it, "debug hook failed") }
        }
    }
}

/** Foreground so the process stays unfrozen for the length of the analysis. */
class AutomixDebugService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Automix debug", NotificationManager.IMPORTANCE_LOW))
        val notification =
            Notification
                .Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Automix debug analysis")
                .build()
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        debugScope.launch {
            try {
                intent?.let { runDebugAnalysis(it) }
            } catch (e: Exception) {
                Timber.tag(AutomixAnalysisScheduler.TAG).w(e, "debug analysis failed")
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private companion object {
        const val CHANNEL = "automix_debug"
        const val NOTIFICATION_ID = 7611
    }
}

private suspend fun runDebugAnalysis(intent: Intent) {
    val scheduler = GlobalContext.get().get<AutomixAnalysisScheduler>()
    val id = intent.getStringExtra("id") ?: "debug"
    val url =
        intent.getStringExtra("url")
            ?: intent.getStringExtra("uri")
            ?: documentUri(checkNotNull(intent.getStringExtra("doc")) { "Need doc, uri or url" }).toString()
    val resource =
        PlaybackResource(
            videoId = id,
            url = url,
            headers = emptyMap(),
            loudnessDb = null,
            expiresAt = null,
            contentLengthBytes = intent.getLongExtra("size", -1L).takeIf { it > 0L },
            requireBoundedRange = false,
        )
    val durationMs = intent.getIntExtra("dur", 0) * 1000L
    if (intent.hasExtra("prio")) scheduler.analysisPriority = intent.getIntExtra("prio", 0)
    if (intent.hasExtra("pipe")) scheduler.pipelined = intent.getBooleanExtra("pipe", true)
    scheduler.debugUnknownLength = intent.getBooleanExtra("unknownlen", false)
    scheduler.debugRemoteContent = intent.getBooleanExtra("remote", false)
    repeat(intent.getIntExtra("repeat", 1)) { run ->
        val label = "DEBUG#${run + 1}"
        val cache = intent.getBooleanExtra("cache", false)
        val outcome = scheduler.analyzeResource(id, resource, durationMs, label, useCache = cache, respectSetting = false)
        if (outcome !is AnalysisOutcome.Done) Timber.tag(AutomixAnalysisScheduler.TAG).w("debug analysis: %s", outcome)
    }
}

private fun documentUri(documentId: String): Uri =
    DocumentsContract.buildDocumentUriUsingTree(Settings.shared.customDownloadPath.toUri(), documentId)

private fun listDocuments(
    context: Context,
    documentId: String,
) {
    val tree = Settings.shared.customDownloadPath.toUri()
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
    val projection =
        arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
    context.contentResolver.query(children, projection, null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
            val (id, size, mime) = Triple(cursor.getString(0), cursor.getLong(1), cursor.getString(2))
            Timber.tag(AutomixAnalysisScheduler.TAG).i("doc %s size=%d mime=%s", id, size, mime)
        }
    }
}
