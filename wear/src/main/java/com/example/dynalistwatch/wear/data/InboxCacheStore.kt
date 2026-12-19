package com.example.dynalistwatch.wear.data

import android.content.Context
import android.util.Log
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class InboxCacheStore(private val context: Context) {
    companion object {
        private const val TAG = "DynalistWatch"
        private const val CACHE_FILE_NAME = "inbox_cache.json"
    }

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Serializable
    private data class PersistedCachedInbox(
        val fileId: String,
        val inboxRootNodeId: String? = null,
        val title: String,
        val nodesById: Map<String, DynalistNode>,
        val parentById: Map<String, String?>,
        val rootNodeIds: List<String>,
        val fetchedAtEpochMs: Long = 0,
        val tokenHash: String = ""
    )

    suspend fun read(): CachedInbox? = withContext(Dispatchers.IO) {
        return@withContext try {
            val raw = AtomicFile(File(context.filesDir, CACHE_FILE_NAME)).openRead().bufferedReader().use { it.readText() }
            if (raw.isBlank()) {
                null
            } else {
                val persisted = json.decodeFromString<PersistedCachedInbox>(raw)
                CachedInbox(
                    fileId = persisted.fileId,
                    inboxRootNodeId = persisted.inboxRootNodeId,
                    title = persisted.title,
                    nodesById = persisted.nodesById,
                    parentById = persisted.parentById,
                    rootNodeIds = persisted.rootNodeIds,
                    fetchedAtEpochMs = persisted.fetchedAtEpochMs,
                    tokenHash = persisted.tokenHash
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: FileNotFoundException) {
            null
        } catch (error: Exception) {
            Log.w(TAG, "Unable to read inbox cache from disk", error)
            null
        }
    }

    suspend fun write(cachedInbox: CachedInbox) = withContext(Dispatchers.IO) {
        val persisted = PersistedCachedInbox(
            fileId = cachedInbox.fileId,
            inboxRootNodeId = cachedInbox.inboxRootNodeId,
            title = cachedInbox.title,
            nodesById = cachedInbox.nodesById,
            parentById = cachedInbox.parentById,
            rootNodeIds = cachedInbox.rootNodeIds,
            fetchedAtEpochMs = cachedInbox.fetchedAtEpochMs,
            tokenHash = cachedInbox.tokenHash
        )
        val raw = json.encodeToString(PersistedCachedInbox.serializer(), persisted)
        val file = AtomicFile(File(context.filesDir, CACHE_FILE_NAME))
        val stream = file.startWrite()
        try {
            stream.write(raw.toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }
}
