package com.ai.assistance.operit.api.chat.enhance

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

// A slow read must not hold up the next four. Join all workers before crossing a write barrier.
internal suspend fun <T> runIndependentReads(items: List<T>, execute: suspend (T) -> Unit) {
    if (items.isEmpty()) return
    coroutineScope {
        val next = AtomicInteger()
        List(minOf(4, items.size)) {
            async(Dispatchers.IO) {
                while (true) {
                    ensureActive()
                    val index = next.getAndIncrement()
                    if (index >= items.size) break
                    execute(items[index])
                }
            }
        }.awaitAll()
    }
}
