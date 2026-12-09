/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. A plain java.io folder for [AnalysisStore], shared by Android and desktop.
 */

package com.metrolist.shared.playback.automix

import java.io.File
import java.io.IOException

/**
 * [AnalysisDirectory] over a java.io folder. Writes go to `<name>.tmp` and are renamed over the target,
 * which is atomic on Android and Linux/macOS. Windows refuses to rename over an existing file, so there
 * the target is deleted first; a crash in that gap loses one cache entry, which is simply recomputed.
 * Uses java.io only because minSdk 24 predates `java.nio.file`.
 */
class FileAnalysisDirectory(
    private val folder: File,
) : AnalysisDirectory {
    override fun list(): List<AnalysisFileInfo> {
        val files = folder.listFiles() ?: return emptyList()
        val result = ArrayList<AnalysisFileInfo>(files.size)
        for (file in files) {
            when {
                file.name.endsWith(TEMP_SUFFIX) -> file.delete()
                file.name.endsWith(".json") && file.isFile -> result += AnalysisFileInfo(file.name, file.length(), file.lastModified())
            }
        }
        return result
    }

    override fun read(name: String): String? {
        val file = File(folder, name)
        return if (file.isFile) file.readText(Charsets.UTF_8) else null
    }

    override fun exists(name: String): Boolean = File(folder, name).isFile

    override fun writeAtomic(
        name: String,
        content: String,
    ) {
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Cannot create $folder")
        val target = File(folder, name)
        val temp = File(folder, name + TEMP_SUFFIX)
        try {
            temp.writeText(content, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.delete()
                if (!temp.renameTo(target)) throw IOException("Cannot replace $target")
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    override fun delete(name: String) {
        File(folder, name).delete()
    }

    override fun touch(
        name: String,
        timeMs: Long,
    ) {
        File(folder, name).setLastModified(timeMs)
    }

    private companion object {
        const val TEMP_SUFFIX = ".tmp"
    }
}
