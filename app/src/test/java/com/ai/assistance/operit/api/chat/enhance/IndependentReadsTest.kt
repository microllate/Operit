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
    fun onlySimpleLiteralTerminalReadsShareABatch() {
        assertEquals("default", terminalReadKey("ls -la /工作区", null))
        assertEquals("read1", terminalReadKey("head -n 20 /tmp/a.txt", " read1 "))
        for (command in listOf("cat ./a", "cat /a > /b", "ls /a; rm /b", "cat /a | wc",
            "cat /a\ntouch /b", "cat /a$(id)", "tail -f /a", "python /a.py", "su -c id")) {
            assertTrue(command, terminalReadKey(command, "read1") == null)
        }
    }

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
