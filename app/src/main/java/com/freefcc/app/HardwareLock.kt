package com.freefcc.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide serialization for every controller-/aircraft-facing DUML write.
 *
 * [FccViewModel] (UI-triggered operations) and [FccKeepaliveService] (background
 * post-Home-Point apply / periodic mode) are separate Android components with no
 * shared instance, so the lock lives here as a singleton both can reach.
 *
 * [busy] mirrors user-facing operations only: background keepalive ticks take a
 * silent lease so the UI reflects work the user started without flickering on
 * every tick. User-initiated callers wait briefly via [tryBeginWithin] so a
 * background tick in flight does not abort an explicit action.
 */
object HardwareLock {

    private val mutex = Mutex()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /**
     * An owner-bound, idempotent lock lease. Only the lease returned by
     * [tryBegin] can release its acquisition, so one component cannot
     * accidentally unlock another component's hardware operation.
     */
    class Lease internal constructor(private val owner: Any) : AutoCloseable {
        private val closed = AtomicBoolean(false)

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                release(owner)
            }
        }
    }

    /**
     * Claims the lock for one operation, or returns null if it is already held.
     *
     * @param silent keepalive ticks pass true: they take the lock without
     *   raising [busy], so background writes never disable the UI's buttons.
     */
    fun tryBegin(silent: Boolean = false): Lease? {
        val owner = Any()
        if (!mutex.tryLock(owner)) return null
        if (!silent) _busy.value = true
        return Lease(owner)
    }

    /**
     * Like [tryBegin], but waits up to [timeoutMs] for a running operation to
     * finish. Used by user-initiated work that must not fail just because a
     * background keepalive tick happened to be in flight.
     */
    fun tryBeginWithin(timeoutMs: Long, silent: Boolean = false): Lease? {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(0L)
        while (true) {
            tryBegin(silent)?.let { return it }
            if (System.currentTimeMillis() >= deadline) return null
            try {
                Thread.sleep(25)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
    }

    private fun release(owner: Any) {
        _busy.value = false
        mutex.unlock(owner)
    }
}
