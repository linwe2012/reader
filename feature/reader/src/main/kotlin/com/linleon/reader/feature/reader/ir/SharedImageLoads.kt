package com.linleon.reader.feature.reader.ir

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Semaphore

/**
 * Shares active decodes across callers. Waiting callers remain cancellable, while a decode that
 * has started survives a page switch. At most [parallelism] decodes can be retained.
 */
internal class SharedImageLoads<K : Any, V : Any>(
    parallelism: Int = 2,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val permits = Semaphore(parallelism)
    private val lock = Any()
    private val active = mutableMapOf<K, Deferred<V?>>()
    private var closed = false

    suspend fun load(
        key: K,
        decode: suspend () -> V?,
    ): V? {
        val existing =
            synchronized(lock) {
                if (closed) return null
                active[key]
            }
        if (existing != null) return existing.await()

        permits.acquire()
        val task =
            synchronized(lock) {
                if (closed) {
                    permits.release()
                    return null
                }
                active[key]?.also { permits.release() } ?: scope
                    .async(start = CoroutineStart.LAZY) {
                        decode()
                    }.also { created ->
                        active[key] = created
                        created.invokeOnCompletion {
                            synchronized(lock) { if (active[key] === created) active.remove(key) }
                            permits.release()
                        }
                        created.start()
                    }
            }
        return task.await()
    }

    override fun close() {
        synchronized(lock) { closed = true }
        scope.cancel()
    }
}
