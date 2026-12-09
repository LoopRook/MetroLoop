/**
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background colour extraction. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.background

import androidx.compose.ui.graphics.ImageBitmap
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.metrolist.shared.ui.utils.configurePreparedArtwork
import com.metrolist.shared.ui.utils.toImageBitmap
import com.metrolist.shared.utils.artworkColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** Palettes kept per artwork URL; extracting one costs a decode and a quantise, so a skip back is free. */
private const val MESH_PALETTE_CACHE_SIZE = 32

/**
 * Per-URL palette cache. Only touched from the UI thread (composable reads and the continuation after
 * [extractMeshPalette] returns), so it needs no lock.
 */
internal object MeshPaletteCache {
    private val entries = LinkedHashMap<String, MeshPalette>()

    operator fun get(url: String?): MeshPalette? {
        if (url == null) return null
        val hit = entries.remove(url) ?: return null
        entries[url] = hit
        return hit
    }

    operator fun set(
        url: String,
        palette: MeshPalette,
    ) {
        entries.remove(url)
        entries[url] = palette
        while (entries.size > MESH_PALETTE_CACHE_SIZE) entries.remove(entries.keys.first())
    }
}

/**
 * Loads [url] as a small bitmap (the same 128 px request the theme colour extractor uses, so the image
 * loader's cache is shared) and picks the mesh colours from it. The decode runs on the IO dispatcher and
 * the quantising on Default; nothing here touches the main thread. Null when the image cannot be loaded.
 */
internal suspend fun extractMeshPalette(
    context: PlatformContext,
    url: String,
): MeshPalette? {
    val pixels =
        withContext(Dispatchers.IO) {
            try {
                val request =
                    ImageRequest
                        .Builder(context)
                        .artworkColors(url)
                        .configurePreparedArtwork()
                        .build()
                val image = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image
                image?.toImageBitmap()?.readAllPixels()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } ?: return null
    return withContext(Dispatchers.Default) { selectMeshColors(quantizeMeshSwatches(pixels)) }
}

private fun ImageBitmap.readAllPixels(): IntArray {
    val buffer = IntArray(width * height)
    readPixels(buffer)
    return buffer
}
