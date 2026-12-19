package com.example.dynalistwatch.wear.data

import android.net.Uri
import android.util.Log
import com.example.dynalistwatch.wear.storage.WatchAuthorization
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException

data class WatchListItem(
    val id: String,
    val text: String,
    val hasChildren: Boolean,
    val heading: Int,
    val color: Int
) {
    val previewText: String = if (text.length > 300) text.take(299) + "…" else text
}

data class BrowseResult(val title: String, val currentNodeId: String?, val items: List<WatchListItem>)

data class CachedInbox(
    val fileId: String,
    val inboxRootNodeId: String?,
    val title: String,
    val nodesById: Map<String, DynalistNode>,
    val parentById: Map<String, String?>,
    val rootNodeIds: List<String>,
    val fetchedAtEpochMs: Long,
    val tokenHash: String = ""
)

class InboxRepository(
    private val api: DynalistApi,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val now: () -> Long = System::currentTimeMillis
) {
    companion object {
        private const val TAG = "DynalistWatch"
        private const val LOCAL_NODE_PREFIX = "local-"
        private const val EXPIRY_TOLERANCE_MS = 30_000L
    }

    constructor(api: DynalistApi, cacheStore: InboxCacheStore) : this(api) {
        this.cacheStore = cacheStore
    }

    private var cacheStore: InboxCacheStore? = null
    private var cache: CachedInbox? = null
    private var cacheLoaded = false
    private val cacheLock = Mutex()
    private val refreshLock = Mutex()

    suspend fun browse(
        authorization: WatchAuthorization,
        currentNodeId: String?,
        forceRefresh: Boolean = false
    ): Result<BrowseResult> = repositoryResult {
        buildBrowseResult(loadInbox(authorization, forceRefresh), currentNodeId)
    }

    suspend fun syncAddItem(
        authorization: WatchAuthorization,
        currentNodeId: String?,
        content: String
    ): Result<Unit> = repositoryResult {
        if (content.isBlank()) return@repositoryResult
        val inbox = loadInbox(authorization, false)
        if (currentNodeId == null) {
            api.addInboxItem(
                "${authorization.serverUrl}/api/inbox/items",
                bearer(authorization),
                AddInboxItemRequest(content, 0)
            )
        } else {
            val response = api.editDocument(
                editUrl(authorization.serverUrl, inbox.fileId),
                bearer(authorization),
                EditDocumentRequest(
                    listOf(NodeChange("insert", parentId = currentNodeId, index = 0, content = content))
                )
            )
            check(response.changeCount == 1) { "The server did not confirm the insert." }
        }
    }

    suspend fun applyLocalDelete(nodeId: String): Result<Unit> = repositoryResult {
        if (nodeId.isBlank()) return@repositoryResult
        cacheLock.withLock {
            ensureCacheLoaded()
            val existing = cache ?: return@withLock
            if (!existing.nodesById.containsKey(nodeId)) return@withLock
            val nodes = existing.nodesById.toMutableMap()
            val parents = existing.parentById.toMutableMap()
            val roots = existing.rootNodeIds.toMutableList()
            val toRemove = mutableSetOf<String>()
            collectSubtreeNodeIds(nodeId, nodes, toRemove)
            val parentId = parents[nodeId]
            if (parentId == null) roots.remove(nodeId) else nodes[parentId]?.let { parent ->
                nodes[parentId] = parent.copy(children = parent.children.filterNot { it == nodeId })
            }
            for (id in toRemove) {
                nodes.remove(id)
                parents.remove(id)
                roots.remove(id)
            }
            updateCacheLocked(existing.copy(nodesById = nodes, parentById = parents, rootNodeIds = roots))
        }
    }

    suspend fun syncDeleteItem(
        authorization: WatchAuthorization,
        nodeId: String
    ): Result<Unit> = repositoryResult {
        require(nodeId.isNotBlank()) { "Select an item to delete." }
        check(!nodeId.startsWith(LOCAL_NODE_PREFIX)) { "Item is still being saved." }
        val inbox = loadInbox(authorization, false)
        refreshLock.withLock {
            val response = api.editDocument(
                editUrl(authorization.serverUrl, inbox.fileId),
                bearer(authorization),
                EditDocumentRequest(listOf(NodeChange("delete", nodeId = nodeId)))
            )
            check(response.changeCount == 1) { "The server did not confirm the deletion." }
            applyLocalDelete(nodeId).getOrThrow()
        }
    }

    suspend fun refreshFromNetwork(authorization: WatchAuthorization): Result<CachedInbox> =
        repositoryResult { loadInbox(authorization, true) }

    private suspend fun loadInbox(
        authorization: WatchAuthorization,
        forceRefresh: Boolean
    ): CachedInbox {
        require(authorization.isConfigured) {
            "Open the phone companion, enter the Toolkit URL, and sign in with Authelia."
        }
        check(
            authorization.expiresAtEpochMs <= 0 ||
                now() + EXPIRY_TOLERANCE_MS < authorization.expiresAtEpochMs
        ) { "Authelia access expired. Connect the phone and tap Refresh and sync watch." }

        val tokenHash = authorizationFingerprint(authorization)
        val existing = cacheLock.withLock {
            ensureCacheLoaded()
            cache?.takeIf { it.tokenHash == tokenHash }
        }
        if (!forceRefresh && existing != null) return existing

        return refreshLock.withLock {
            val latest = cacheLock.withLock { cache?.takeIf { it.tokenHash == tokenHash } }
            if (!forceRefresh && latest != null) return@withLock latest
            val response = api.getInbox(
                "${authorization.serverUrl}/api/inbox",
                bearer(authorization)
            )
            val nodes = linkedMapOf<String, DynalistNode>()
            val parents = linkedMapOf<String, String?>()
            val pending = ArrayDeque<Pair<ApiNode, String?>>()
            pending.add(response.node to null)
            while (pending.isNotEmpty()) {
                val (node, parentId) = pending.removeFirst()
                nodes[node.id] = DynalistNode(
                    node.id, node.content, node.heading, node.color, node.children.map { it.id }
                )
                parents[node.id] = parentId
                node.children.forEach { pending.add(it to node.id) }
            }
            val computed = CachedInbox(
                fileId = response.documentId,
                inboxRootNodeId = response.nodeId,
                title = response.node.content.ifBlank { "Inbox" },
                nodesById = nodes,
                parentById = parents,
                rootNodeIds = listOf(response.nodeId),
                fetchedAtEpochMs = now(),
                tokenHash = tokenHash
            )
            cacheLock.withLock { updateCacheLocked(computed) }
            computed
        }
    }

    private suspend fun ensureCacheLoaded() {
        if (!cacheLoaded) {
            cache = cacheStore?.read()
            cacheLoaded = true
        }
    }

    private suspend fun updateCacheLocked(updated: CachedInbox) {
        cache = updated
        try {
            cacheStore?.write(updated)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Inbox is available in memory but could not be persisted", error)
        }
    }

    private fun collectSubtreeNodeIds(
        nodeId: String,
        nodes: Map<String, DynalistNode>,
        accumulator: MutableSet<String>
    ) {
        val pending = ArrayDeque<String>()
        pending.add(nodeId)
        while (pending.isNotEmpty()) {
            val next = pending.removeLast()
            if (accumulator.add(next)) pending.addAll(nodes[next]?.children.orEmpty())
        }
    }

    suspend fun isStale(): Boolean = cacheLock.withLock {
        val age = now() - (cache?.fetchedAtEpochMs ?: 0L)
        cache == null || age < 0 || age >= 5 * 60 * 1000L
    }

    private suspend fun <T> repositoryResult(block: suspend () -> T): Result<T> =
        withContext(dispatcher) {
            try {
                Result.success(block())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: HttpException) {
                val message = when (error.code()) {
                    401 -> "Authelia access expired. Open the phone companion and sync again."
                    403 -> "Authelia did not grant Dynalist API access."
                    else -> "Toolkit request failed with HTTP ${error.code()}."
                }
                Result.failure(IllegalStateException(message, error))
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    private fun authorizationFingerprint(authorization: WatchAuthorization): String =
        MessageDigest.getInstance("SHA-256")
            .digest("${authorization.serverUrl}\u0000${authorization.accessToken}".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun bearer(authorization: WatchAuthorization) = "Bearer ${authorization.accessToken}"

    private fun editUrl(serverUrl: String, documentId: String) =
        "$serverUrl/api/documents/${Uri.encode(documentId)}/edit"

    private fun buildBrowseResult(inbox: CachedInbox, currentNodeId: String?): BrowseResult {
        val active = currentNodeId?.takeIf { it in inbox.nodesById } ?: inbox.inboxRootNodeId
        val childIds = if (active == null) inbox.rootNodeIds else inbox.nodesById[active]?.children.orEmpty()
        val items = childIds.mapNotNull { id ->
            val node = inbox.nodesById[id] ?: return@mapNotNull null
            WatchListItem(
                node.id,
                node.content.ifBlank { "(empty item)" },
                node.children.isNotEmpty(),
                node.heading.coerceIn(0, 3),
                node.color.coerceIn(0, 6)
            )
        }
        val title = active?.let { inbox.nodesById[it]?.content }?.ifBlank { inbox.title } ?: inbox.title
        return BrowseResult(title, active, items)
    }
}
