package com.example.travelmate.ui.trip

import java.net.URI

/** Use Wikimedia's standard thumbnail widths without changing the catalog's source or credit. */
internal object CommonsThumbnails {
    private val originalPath = Regex("^/wikipedia/commons/([0-9a-f])/([0-9a-f]{2})/([^/]+\\.(?:jpe?g|png|webp))$", RegexOption.IGNORE_CASE)
    private val standardWidths = listOf(250, 500, 960, 1280)

    data class Request(val url: String, val size: Int)

    fun forDisplay(url: String, size: Int): Request {
        val original = Request(url, size)
        val uri = runCatching { URI(url) }.getOrNull() ?: return original
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            !uri.host.equals("upload.wikimedia.org", ignoreCase = true) ||
            uri.port != -1 || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null
        ) return original
        val match = originalPath.matchEntire(uri.rawPath.orEmpty()) ?: return original
        val (prefix, hash, file) = match.destructured
        if (!hash.startsWith(prefix, ignoreCase = true)) return original
        val width = standardWidths.firstOrNull { it >= size } ?: standardWidths.last()
        return Request("https://upload.wikimedia.org/wikipedia/commons/thumb/$prefix/$hash/$file/${width}px-$file", width)
    }
}
