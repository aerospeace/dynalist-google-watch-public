package com.example.dynalistwatch.wear.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.*
import com.example.dynalistwatch.wear.storage.WatchAuthorization
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class InboxRepositoryTest {
    private fun authorization(token: String = "token") =
        WatchAuthorization("https://dynalist.example.com", token, Long.MAX_VALUE)

    @Test fun cachedNavigationDoesNotReadNetwork() = runTest {
        val api = FakeDynalistApi()
        val repository = InboxRepository(api, StandardTestDispatcher(testScheduler))
        assertEquals(2, repository.browse(authorization(), null).getOrThrow().items.size)
        assertEquals("Nested task", repository.browse(authorization(), "folder").getOrThrow().items.single().text)
        assertEquals(1, api.reads)
    }

    @Test fun networkRefreshDoesNotBlockCachedNavigation() = runTest {
        val api = FakeDynalistApi()
        val repository = InboxRepository(api, StandardTestDispatcher(testScheduler))
        repository.browse(authorization(), null).getOrThrow()
        val gate = CompletableDeferred<Unit>()
        api.onRead = { gate.await(); FakeDynalistApi.document() }
        val refresh = async { repository.refreshFromNetwork(authorization()) }
        runCurrent()
        assertFalse(refresh.isCompleted)
        assertEquals("Nested task", repository.browse(authorization(), "folder").getOrThrow().items.single().text)
        gate.complete(Unit)
        refresh.await().getOrThrow()
    }

    @Test fun failedRefreshRetainsOfflineCache() = runTest {
        val api = FakeDynalistApi()
        val repository = InboxRepository(api, StandardTestDispatcher(testScheduler))
        val first = repository.browse(authorization(), null).getOrThrow()
        api.onRead = { error("offline") }
        assertTrue(repository.refreshFromNetwork(authorization()).isFailure)
        assertEquals(first, repository.browse(authorization(), null).getOrThrow())
    }

    @Test fun changingTokenNeverReturnsPreviousAccountsCache() = runTest {
        val api = FakeDynalistApi()
        val repository = InboxRepository(api, StandardTestDispatcher(testScheduler))
        repository.browse(authorization("first-token"), null).getOrThrow()
        api.onRead = { error("offline") }
        assertTrue(repository.browse(authorization("second-token"), null).isFailure)
        assertEquals(2, api.reads)
    }

    @Test fun freshnessExpiresAndLocalChangesDoNotExtendIt() = runTest {
        var now = 1_000_000L
        val repository = InboxRepository(FakeDynalistApi(), StandardTestDispatcher(testScheduler)) { now }
        repository.browse(authorization(), null).getOrThrow()
        assertFalse(repository.isStale())
        now += 300_001
        repository.applyLocalDelete("leaf").getOrThrow()
        assertTrue(repository.isStale())
    }

    @Test fun cancellationIsPropagated() = runTest {
        val api = FakeDynalistApi().apply { onRead = { throw CancellationException("cancelled") } }
        try {
            InboxRepository(api, StandardTestDispatcher(testScheduler)).browse(authorization(), null)
            fail("Cancellation must not become a Result failure")
        } catch (_: CancellationException) { }
    }

    @Test fun blankAuthorizationDoesNotMakeNetworkRequests() = runTest {
        val api = FakeDynalistApi()
        val blank = WatchAuthorization("", "", 0)
        assertTrue(InboxRepository(api, StandardTestDispatcher(testScheduler)).browse(blank, null).isFailure)
        assertEquals(0, api.reads)
    }

    @Test fun deepSubtreeDeletionDoesNotOverflowStack() = runTest {
        val api = FakeDynalistApi().apply {
            onRead = {
                var node = ApiNode("10000")
                for (n in 9_999 downTo 0) node = ApiNode("$n", children = listOf(node))
                InboxResponse("file", "0", node)
            }
        }
        val repository = InboxRepository(api, StandardTestDispatcher(testScheduler))
        repository.browse(authorization(), null).getOrThrow()
        repository.applyLocalDelete("1").getOrThrow()
        assertTrue(repository.browse(authorization(), null).getOrThrow().items.isEmpty())
    }
}
