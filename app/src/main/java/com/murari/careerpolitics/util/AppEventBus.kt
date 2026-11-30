package com.murari.careerpolitics.util

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterIsInstance

/**
 * Lightweight, coroutine-based event bus replacing greenrobot EventBus.
 *
 * Producers call [post]; consumers collect from [on] with a reified type filter.
 * Lifecycle is managed by the collecting coroutine scope — no manual
 * register/unregister needed.
 */
object AppEventBus {

    private val _events = MutableSharedFlow<Any>(extraBufferCapacity = 64)
    val events = _events.asSharedFlow()

    /** Emit an event. Non-suspending; drops if buffer overflows (unlikely). */
    fun post(event: Any) {
        _events.tryEmit(event)
    }

    /** Collect events of a specific type. */
    inline fun <reified T> on(): Flow<T> = events.filterIsInstance<T>()
}