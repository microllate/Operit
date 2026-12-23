package com.ai.assistance.operit.api.chat.enhance

import java.util.concurrent.atomic.AtomicIntegerArray
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndependentReadsTest {
    @Test
    fun aFreeWorkerStartsTheFifthReadWhileThreeAreStillBusy() = runBlocking {
        withTimeout(5000L) {
            val started = Channel<Int>(Channel.UNLIMITED)
            val gates = List(9) { CompletableDeferred<Unit>() }
            val counts = AtomicIntegerArray(gates.size)
            val job = launch {
                runIndependentReads(gates.indices.toList()) { index ->
                    counts.incrementAndGet(index)
                    started.send(index)
                    gates[index].await()
                }
            }
            assertEquals(setOf(0, 1, 2, 3), List(4) { started.receive() }.toSet())
            assertTrue(started.tryReceive().isFailure)
            gates[2].complete(Unit)
            assertEquals(4, started.receive())
            gates.forEach { it.complete(Unit) }
            job.join()
            gates.indices.forEach { assertEquals(1, counts.get(it)) }
        }
    }
}
