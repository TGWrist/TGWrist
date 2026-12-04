package com.tgwrist.app.media

import android.net.Uri

/** URI used by Media3 to identify a video that is read through TDLib. */
object TdlibVideoUri {
    private const val SCHEME = "tgfile"
    private const val AUTHORITY = "video"

    data class Request(
        val fileId: Int,
        val size: Long,
        val durationSeconds: Int,
        val mimeType: String,
    )

    fun build(fileId: Int, size: Long, durationSeconds: Int, mimeType: String): String =
        Uri.Builder()
            .scheme(SCHEME)
            .authority(AUTHORITY)
            .appendPath(fileId.toString())
            .appendQueryParameter("size", size.coerceAtLeast(0L).toString())
            .appendQueryParameter("duration", durationSeconds.coerceAtLeast(0).toString())
            .appendQueryParameter("mime", mimeType.ifBlank { "video/mp4" })
            .build()
            .toString()

    fun parse(uri: Uri): Request? {
        if (uri.scheme != SCHEME || uri.authority != AUTHORITY) return null
        val fileId = uri.pathSegments.lastOrNull()?.toIntOrNull() ?: return null
        return Request(
            fileId = fileId,
            size = uri.getQueryParameter("size")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            durationSeconds = uri.getQueryParameter("duration")?.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            mimeType = uri.getQueryParameter("mime").orEmpty().ifBlank { "video/mp4" },
        )
    }
}
