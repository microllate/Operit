package com.ai.assistance.operit.api.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder

// Edge Read Aloud v2 wire format, based on rany2/edge-tts (LGPL-3.0).
internal object EdgeSpeechHandshake {
    private val initial = intArrayOf(
        0x6a09e667.toInt(), 0xbb67ae85.toInt(), 0x3c6ef372.toInt(), 0xa54ff53a.toInt(),
        0x510e527f.toInt(), 0x9b05688c.toInt(), 0x1f83d9ab.toInt(), 0x5be0cd19.toInt(),
    )
    private val firstBlockState = intArrayOf(
        0xfd9fbea2.toInt(), 0x91243ce7.toInt(), 0xbe499094.toInt(), 0xcd2e1e0a.toInt(),
        0x6c006f49.toInt(), 0x04bd35ab.toInt(), 0xfeb0a7e4.toInt(), 0x03effbd2.toInt(),
    )
    private val firstBlockSchedule = intArrayOf(
        0xeb24bf9e.toInt(), 0x1558691f.toInt(), 0xa0c09ee2.toInt(), 0x0cfa32ba.toInt(),
        0xa622ee8c.toInt(), 0xd1dd9491.toInt(), 0xc0dd25a0.toInt(), 0xf9e70ab6.toInt(),
        0xf0c31573.toInt(), 0x7058ce4e.toInt(), 0x7188e606.toInt(), 0x00e5ab33.toInt(),
        0xd258b060.toInt(), 0x72766564.toInt(),
    )
    private val roundConstants = intArrayOf(
        0x428a2f98.toInt(), 0x71374491.toInt(), 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
        0x3956c25b.toInt(), 0x59f111f1.toInt(), 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01.toInt(), 0x243185be.toInt(), 0x550c7dc3.toInt(),
        0x72be5d74.toInt(), 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6.toInt(), 0x240ca1cc.toInt(),
        0x2de92c6f.toInt(), 0x4a7484aa.toInt(), 0x5cb0a9dc.toInt(), 0x76f988da.toInt(),
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
        0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351.toInt(), 0x14292967.toInt(),
        0x27b70a85.toInt(), 0x2e1b2138.toInt(), 0x4d2c6dfc.toInt(), 0x53380d13.toInt(),
        0x650a7354.toInt(), 0x766a0abb.toInt(), 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
        0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070.toInt(),
        0x19a4c116.toInt(), 0x1e376c08.toInt(), 0x2748774c.toInt(), 0x34b0bcb5.toInt(),
        0x391c0cb3.toInt(), 0x4ed8aa4a.toInt(), 0x5b9cca4f.toInt(), 0x682e6ff3.toInt(),
        0x748f82ee.toInt(), 0x78a5636f.toInt(), 0x84c87814.toInt(), 0x8cc70208.toInt(),
        0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )
    private val coefficients = intArrayOf(
        0xe82e91b1.toInt(), 0x44de24c6.toInt(), 0x3beb65bc.toInt(), 0xc89c5933.toInt(),
        0x8d1ec211.toInt(), 0x314ef5d5.toInt(), 0xe92491b1.toInt(), 0xf0a5b9d5.toInt(),
        0x06064cf3.toInt(), 0xda79fa60.toInt(), 0xbed20560.toInt(), 0x89f9c9f8.toInt(),
        0x35fa38c6.toInt(), 0xcb49e3c6.toInt(),
    )
    private val offsets = intArrayOf(
        0xb32700d0.toInt(), 0x88dff51d.toInt(), 0x29514038.toInt(), 0xb328cbdf.toInt(),
        0xd405b4d5.toInt(), 0x26e55f3c.toInt(), 0x607801c6.toInt(), 0x82b2c1fb.toInt(),
        0xfa51a3da.toInt(), 0x207cc464.toInt(), 0x3c3c74f3.toInt(), 0xd2d14b61.toInt(),
        0xbb04a2c1.toInt(), 0xc5626167.toInt(),
    )

    fun verification(token: String, unixSeconds: Long): String {
        val seconds = unixSeconds + 11_644_473_600L
        val ticks = (seconds - seconds % 300) * 10_000_000L
        val input = (ticks.toString() + token).toByteArray(Charsets.US_ASCII)
        val digest = digest(input)
        return hex(checksum(input, digest)) + "-" + hex(digest)
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it.toInt() and 255) }

    private fun rotate(value: Int, distance: Int) = Integer.rotateRight(value, distance)

    private fun sigma0(value: Int) = rotate(value, 7) xor rotate(value, 18) xor (value ushr 3)

    private fun sigma1(value: Int) = rotate(value, 17) xor rotate(value, 19) xor (value ushr 10)

    private fun rounds(state: IntArray, words: IntArray, start: Int): IntArray {
        val working = state.copyOf()
        for (index in start until 64) {
            val a = working[0]
            val b = working[1]
            val c = working[2]
            val e = working[4]
            val f = working[5]
            val g = working[6]
            val constant = if (start == 14 && index == 14) 0xc9dc06a7.toInt() else roundConstants[index]
            val sum1 = rotate(e, 6) xor rotate(e, 11) xor rotate(e, 25)
            val sum0 = rotate(a, 2) xor rotate(a, 13) xor rotate(a, 22)
            val t1 = working[7] + sum1 + (g xor (e and (f xor g))) + constant + words[index]
            val t2 = sum0 + ((a and b) or (c and (a or b)))
            for (position in 7 downTo 1) working[position] = working[position - 1]
            working[4] += t1
            working[0] = t1 + t2
        }
        return working
    }

    private fun expand(words: IntArray, start: Int) {
        for (index in start until 64) {
            words[index] = sigma1(words[index - 2]) + words[index - 7] +
                sigma0(words[index - 15]) + words[index - 16]
        }
    }

    private fun digest(input: ByteArray): ByteArray {
        val words = IntArray(64)
        val prefix = ByteBuffer.allocate(8).put(0.toByte()).put(input, 0, 7)
        words[14] = prefix.getInt(0)
        words[15] = prefix.getInt(4)
        for (index in 16 until 30) {
            val upper = sigma1(words[index - 2])
            val lower = sigma0(words[index - 15])
            words[index] = firstBlockSchedule[index - 16] +
                (if (index == 16) upper xor 0x000b92c0 else upper) +
                words[index - 7] +
                (if (index == 29) lower xor 0x059c0b80 else lower)
        }
        words[30] = sigma1(words[28]) + words[23] + sigma0(words[15]) +
            words[14] + 0xc9dc06a7.toInt() - roundConstants[14]
        expand(words, 31)
        var state = rounds(firstBlockState, words, 14)
        for (index in state.indices) state[index] += initial[index]

        val totalLength = 57 + input.size
        val padding = (55 - totalLength).mod(64)
        val remaining = ByteBuffer.allocate(input.size - 7 + 1 + padding + 8)
        remaining.put(input, 7, input.size - 7).put(0x80.toByte()).position(remaining.capacity() - 8)
        remaining.putLong(totalLength * 8L).rewind()
        while (remaining.hasRemaining()) {
            for (index in 0 until 16) words[index] = remaining.int
            expand(words, 16)
            val next = rounds(state, words, 0)
            for (index in next.indices) next[index] += state[index]
            state = next
        }
        val result = ByteBuffer.allocate(32)
        state.forEach { result.putInt(it) }
        return result.array()
    }

    private fun checksum(input: ByteArray, digest: ByteArray): ByteArray {
        val keys = ByteBuffer.wrap(digest).order(ByteOrder.LITTLE_ENDIAN)
        val keyA = keys.int or 1
        val keyB = keys.int or 1
        val factors = intArrayOf(keyA * 0x82893933.toInt(), keyB * 0x82893933.toInt())
        val padded = ByteBuffer.allocate((input.size + 8) / 8 * 8).order(ByteOrder.LITTLE_ENDIAN)
        padded.position(1)
        padded.put(input).rewind()
        val terms = IntArray(coefficients.size + padded.capacity() / 4)
        val additions = offsets.copyOf(terms.size)
        coefficients.forEachIndexed { index, value -> terms[index] = value * factors[index % 2] }
        for (index in coefficients.size until terms.size) {
            val word = padded.int
            val even = index % 2 == 0
            terms[index] = word * if (even) keyA else keyB
            additions[index] = rotate(word, 16) * if (even) 0xef0569fb.toInt() else 0xc31713db.toInt()
        }
        terms[coefficients.size] += 0xf2f90b1a.toInt() * factors[0]
        additions[coefficients.size] += 0x0b1a0000
        var swap = 0
        var last = 0
        var state = 0
        var sum = 0
        for (index in terms.indices step 2) {
            val x = terms[index]
            val y = terms[index + 1]
            val left = rotate(additions[index] + x, 16) * 0x76f50f34
            val right = rotate(additions[index + 1] + y, 16) * 0x1881ce3c
            last = rotate(right, 16) * 0x35bd1ec9 + right
            swap += rotate(left, 16) * 0xc3efea97.toInt() + left + last
            state = rotate(state * keyA + x, 16) * 0xcf98b111.toInt()
            state = rotate(state, 16) * 0x87085b9f.toInt()
            state = rotate(state, 16) * 0x12ceb96d
            state = rotate(state, 16) * 0x257e1d83
            sum += state
            state = rotate(state * keyB + y, 16) * 0xa27416f5.toInt()
            state = rotate(state, 16) * 0xd38396ff.toInt()
            state = rotate(state, 16) * 0x7c932b89
            state = rotate(state, 16) * 0xbfa49f69.toInt()
            sum += state
        }
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(last xor state).putInt(swap xor sum).array()
    }
}
