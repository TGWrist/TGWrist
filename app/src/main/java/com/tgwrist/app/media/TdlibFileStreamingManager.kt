package com.tgwrist.app.media

import com.tgwrist.app.runtime.TgClient
import org.drinkless.tdlib.TdApi
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Serializes range requests for each TDLib file. */
internal object TdlibFileStreamingManager {
    private const val REQUEST_TIMEOUT_MS = 30_000L
    private val fileLocks = ConcurrentHashMap<Int, Any>()

    fun <T> withFileLock(fileId: Int, block: () -> T): T {
        val lock = fileLocks.getOrPut(fileId) { Any() }
        return synchronized(lock) { block() }
    }

    fun getFile(fileId: Int): TdApi.File =
        await(TdApi.GetFile(fileId)) { result -> result as? TdApi.File }

    fun getDownloadedPrefixSize(fileId: Int, offset: Long): Long =
        await(TdApi.GetFileDownloadedPrefixSize(fileId, offset)) { result ->
            (result as? TdApi.FileDownloadedPrefixSize)?.size
        }.coerceAtLeast(0L)

    fun downloadRange(fileId: Int, offset: Long, limit: Long): TdApi.File =
        await(TdApi.DownloadFile(fileId, 32, offset, limit, true)) { result ->
            result as? TdApi.File
        }

    private fun <T> await(
        query: TdApi.Function<*>,
        mapper: (TdApi.Object) -> T?,
    ): T {
        val latch = CountDownLatch(1)
        var value: T? = null
        var error: Throwable? = null

        TgClient.send(query) { result ->
            try {
                value = mapper(result)
                if (value == null) {
                    error = IOException("TDLib request failed: ${result.javaClass.simpleName}")
                }
            } catch (throwable: Throwable) {
                error = throwable
            } finally {
                latch.countDown()
            }
        }

        if (!latch.await(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw IOException("TDLib request timed out: ${query.javaClass.simpleName}")
        }
        error?.let { throw IOException("TDLib request failed: ${query.javaClass.simpleName}", it) }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }
}
