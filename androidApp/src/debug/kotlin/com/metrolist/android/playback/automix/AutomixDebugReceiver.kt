/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Debug-only hook that runs one Automix analysis without any UI (task A5).
 *
 * adb shell am broadcast -n com.metroloop.music.debug/com.metrolist.android.playback.automix.AutomixDebugReceiver \
 *   -a com.metroloop.automix.ANALYZE --es doc "primary:Music/Artist/Song.opus" --ei repeat 3
 *
 * Extras: `doc` (a document id under the configured download folder), `uri` (any content: or file: URI), or `url`
 * (an http(s) stream; add `--el size <bytes>`); `id` (cache key, default "debug"); `dur` (seconds, default 0);
 * `repeat` (default 1); `list` (a document id; logs its children); `setting` (a boolean that sets the Automix switch).
 * An analysis ignores the Automix setting, never reads or writes the analysis cache, and logs on tag MetroLoopAutomix.
 */

package com.metrolist.android.playback.automix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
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

class AutomixDebugReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val app = context.applicationContext
        val scheduler = GlobalContext.get().get<AutomixAnalysisScheduler>()
        scope.launch {
            runCatching {
                if (intent.hasExtra("setting")) {
                    // Flips only the Automix key (`--ez setting true|false`); logs the new value.
                    Settings.shared.metroLoopAutomix = intent.getBooleanExtra("setting", false)
                    Timber.tag(AutomixAnalysisScheduler.TAG).i("automix setting = %s", Settings.shared.metroLoopAutomix)
                    return@launch
                }
                intent.getStringExtra("list")?.let { return@launch list(app, it) }
                val id = intent.getStringExtra("id") ?: "debug"
                val url =
                    intent.getStringExtra("url")
                        ?: intent.getStringExtra("uri")
                        ?: checkNotNull(intent.getStringExtra("doc")) { "Need doc, uri or url" }.let { docUri(it).toString() }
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
                repeat(intent.getIntExtra("repeat", 1)) { run ->
                    val label = "DEBUG#${run + 1}"
                    val outcome = scheduler.analyzeResource(id, resource, durationMs, label, useCache = false, respectSetting = false)
                    if (outcome !is AnalysisOutcome.Done) Timber.tag(AutomixAnalysisScheduler.TAG).w("debug analysis: %s", outcome)
                }
            }.onFailure { Timber.tag(AutomixAnalysisScheduler.TAG).w(it, "debug analysis failed") }
        }
    }

    private fun docUri(documentId: String): Uri {
        val tree = Settings.shared.customDownloadPath.toUri()
        return DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
    }

    private fun list(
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

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
