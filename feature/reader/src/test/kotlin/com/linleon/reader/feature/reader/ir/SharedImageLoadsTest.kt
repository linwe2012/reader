package com.linleon.reader.feature.reader.ir

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SharedImageLoadsTest {
    @Test
    fun duplicateDemandSurvivesPrefetchCancellationAndBoundsDecodes() =
        runTest {
            val loads = SharedImageLoads<String, String>(2, StandardTestDispatcher(testScheduler))
            val release = CompletableDeferred<Unit>()
            val started = mutableListOf<String>()

            suspend fun decode(key: String): String {
                started += key
                release.await()
                return key
            }
            val prefetch = async { loads.load("a") { decode("a") } }
            runCurrent()
            val demand = async { loads.load("a") { decode("duplicate") } }
            val neighbor = async { loads.load("b") { decode("b") } }
            val queued = async { loads.load("c") { decode("c") } }
            runCurrent()
            prefetch.cancelAndJoin()
            assertEquals(listOf("a", "b"), started)
            assertFalse(demand.isCompleted)
            release.complete(Unit)
            runCurrent()
            assertEquals("a", demand.await())
            assertEquals("b", neighbor.await())
            assertEquals("c", queued.await())
            assertEquals(listOf("a", "b", "c"), started)
            loads.close()
        }

    @Test
    fun closeCancelsActiveAndRejectsNewLoads() =
        runTest {
            val loads = SharedImageLoads<String, String>(1, StandardTestDispatcher(testScheduler))
            val release = CompletableDeferred<Unit>()
            val waiting =
                async {
                    runCatching {
                        loads.load("a") {
                            release.await()
                            "a"
                        }
                    }
                }
            runCurrent()
            loads.close()
            runCurrent()
            assertFalse(waiting.await().isSuccess)
            assertEquals(null, loads.load("b") { "b" })
        }
}
