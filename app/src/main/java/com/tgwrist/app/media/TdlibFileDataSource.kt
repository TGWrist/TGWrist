package com.tgwrist.app.media

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.min

/** Media3 DataSource that turns TDLib range downloads into a random-access stream. */
@UnstableApi
class TdlibFileDataSource : BaseDataSource(true) {
    private companion object {
        const val PREFETCH_BYTES = 1024L * 1024L
        const val LENGTH_UNSET = -1L
    }

    private var opened = false
    private var dataUri: Uri? = null
    private var fileId = 0
    private var totalSize = 0L
    private var position = 0L
    private var bytesRemaining: Long = LENGTH_UNSET
    private var availableUntil = 0L
    private var filePath = ""
    private var randomAccessFile: RandomAccessFile? = null

    override fun open(dataSpec: DataSpec): Long {
        val request = TdlibVideoUri.parse(dataSpec.uri)
            ?: throw IOException("Unsupported TDLib video URI: ${dataSpec.uri}")

        dataUri = dataSpec.uri
        fileId = request.fileId
        totalSize = request.size
        position = dataSpec.position
        transferInitializing(dataSpec)

        TdlibFileStreamingManager.withFileLock(fileId) {
            refreshFileState()
            if (totalSize <= 0L) totalSize = currentFileSize()
        }

        if (totalSize > 0L && position > totalSize) {
            throw IOException("Position $position is outside file of size $totalSize")
        }

        bytesRemaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            if (totalSize > 0L) totalSize - position else LENGTH_UNSET
        } else {
            dataSpec.length
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val requested = if (bytesRemaining == LENGTH_UNSET) {
            length.toLong()
        } else {
            min(length.toLong(), bytesRemaining)
        }.toInt()

        var result = C.RESULT_END_OF_INPUT
        TdlibFileStreamingManager.withFileLock(fileId) {
            ensureAvailable(requested.toLong())
            val readable = min(requested.toLong(), availableUntil - position).toInt()
            if (readable <= 0) {
                if (bytesRemaining != LENGTH_UNSET && bytesRemaining == 0L) {
                    result = C.RESULT_END_OF_INPUT
                    return@withFileLock
                }
                throw IOException("TDLib did not make bytes available at offset $position")
            }

            val raf = randomAccessFile ?: throw IOException("TDLib video file is not open")
            raf.seek(position)
            val read = raf.read(buffer, offset, readable)
            if (read < 0) throw IOException("Unable to read TDLib video file")

            position += read
            if (bytesRemaining != LENGTH_UNSET) bytesRemaining -= read
            bytesTransferred(read)
            result = read
        }
        return result
    }

    override fun getUri(): Uri? = dataUri

    override fun close() {
        randomAccessFile?.close()
        randomAccessFile = null
        if (opened) transferEnded()
        opened = false
        dataUri = null
        filePath = ""
        availableUntil = 0L
    }

    private fun ensureAvailable(minimumBytes: Long) {
        if (position < availableUntil && availableUntil - position >= minimumBytes) return

        refreshFileState()
        var ready = TdlibFileStreamingManager.getDownloadedPrefixSize(fileId, position)
        if (ready < minimumBytes) {
            val requestedLimit = if (totalSize > 0L) {
                min(PREFETCH_BYTES.coerceAtLeast(minimumBytes), totalSize - position)
            } else {
                PREFETCH_BYTES.coerceAtLeast(minimumBytes)
            }
            if (requestedLimit <= 0L) {
                availableUntil = position
                return
            }
            val downloaded = TdlibFileStreamingManager.downloadRange(fileId, position, requestedLimit)
            updateFileState(downloaded)
            ready = TdlibFileStreamingManager.getDownloadedPrefixSize(fileId, position)
            if (ready == 0L && downloaded.local.isDownloadingCompleted) {
                val size = currentFileSize()
                if (size > position) ready = size - position
            }
        }

        availableUntil = position + ready
        if (totalSize <= 0L && ready == 0L && currentFileSize() > 0L) {
            totalSize = currentFileSize()
        }
        if (bytesRemaining == LENGTH_UNSET && totalSize > 0L) {
            bytesRemaining = (totalSize - position).coerceAtLeast(0L)
        }
    }

    private fun refreshFileState() {
        updateFileState(TdlibFileStreamingManager.getFile(fileId))
    }

    private fun updateFileState(file: org.drinkless.tdlib.TdApi.File) {
        if (file.size > 0L) totalSize = maxOf(totalSize, file.size)
        val path = file.local?.path.orEmpty()
        if (path.isNotBlank() && path != filePath) {
            randomAccessFile?.close()
            filePath = path
            randomAccessFile = RandomAccessFile(path, "r")
        }
    }

    private fun currentFileSize(): Long =
        if (filePath.isNotBlank()) runCatching { randomAccessFile?.length() ?: 0L }.getOrDefault(0L) else 0L
}
