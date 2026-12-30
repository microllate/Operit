package com.ai.assistance.operit.core.tools.agent

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.PixelCopy
import com.ai.assistance.operit.api.chat.llmprovider.CodexScreenUpdate
import com.ai.assistance.operit.data.preferences.DisplayPreferencesManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import com.ai.assistance.operit.api.chat.llmprovider.CodexRequestSession
import com.ai.assistance.operit.api.chat.llmprovider.CodexWebSocketTransport
import com.ai.assistance.operit.ui.common.displays.VirtualDisplayOverlay
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One virtual task, not a foreground chat. Do not retain its screenshots as chat attachments. */
internal class VirtualAgentSession(
    context: Context,
    private val id: String,
    target: String?,
    private val paused: () -> Boolean,
) {
    private val prefs = DisplayPreferencesManager.getInstance(context)
    private val socket = CodexWebSocketTransport(UUID.randomUUID().toString(), ::nextUpdate)
    val request = CodexRequestSession(chatId = null, webSocket = socket)
    private val overlay = VirtualDisplayOverlay.getInstance(context, id)
    private val display = ShowerController.getDisplayId(id)?.takeIf { it > 0 }
    private val calculator = target == CALCULATOR
    val allowsBatch: Boolean get() = calculator && stable && reference != null && overlay.agentTargetPackage() == CALCULATOR
    @Volatile private var reference: IntArray? = null
    private var stable = false
    private var size: Pair<Int, Int>? = null

    fun close() = socket.retire()

    fun prompt(): String = if (!calculator) "" else """
        Launch com.miui.calculator before batching. Only on the visible Xiaomi calculator numeric keypad, arithmetic keys may be batched.
        Output one <answer>keys(x,y;x,y)</answer> with 2-8 actual key centers on the 0..999 grid,
        y=520..959. No other text inside answer. Never batch navigation, dialogs or sensitive actions.
        Verify the displayed result on the next screenshot. Otherwise use the normal single action.
    """.trimIndent()

    fun sameDisplay() = display != null && ShowerController.getDisplayId(id) == display

    // Sample only a thumbnail locally. PixelCopy owns the bitmap until its callback runs.
    private suspend fun sample(): IntArray? = pixels(W, H)

    private suspend fun pixels(width: Int, height: Int): IntArray? = withContext(Dispatchers.Main.immediate) {
        if (Build.VERSION.SDK_INT < 26 || !sameDisplay()) return@withContext null
        val surface = overlay.agentSurface()?.takeIf { it.isValid } ?: return@withContext null
        suspendCancellableCoroutine<IntArray?> { continuation ->
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(surface, bitmap, { status ->
                    val pixels = if (status == PixelCopy.SUCCESS && continuation.isActive) {
                        IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
                    } else null
                    bitmap.recycle()
                    continuation.resume(pixels)
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                // Surface was detached between validation and PixelCopy.request.
                bitmap.recycle()
                continuation.resume(null)
            }
        }
    }

    private fun differs(a: IntArray, b: IntArray, start: Int = 0): Boolean {
        var changed = 0
        for (i in start until a.size) {
            val x = a[i]
            val y = b[i]
            if (abs((x and 255) - (y and 255)) > 24 ||
                abs(((x shr 8) and 255) - ((y shr 8) and 255)) > 24 ||
                abs(((x shr 16) and 255) - ((y shr 16) and 255)) > 24
            ) {
                changed++
                if (changed >= 10) return true
            }
        }
        return false
    }

    // Wait for a changed frame to settle; bound waiting for static screens and animations.
    suspend fun awaitKeyframe(): Boolean {
        val before = reference
        val start = SystemClock.elapsedRealtime()
        var last: IntArray? = null
        var changed = false
        val observed = withTimeoutOrNull(if (size == null) 1800L else 650L) {
            while (sameDisplay()) {
                delay(65)
                val next = sample() ?: continue
                val previous = last
                last = next
                if (before != null && differs(before, next)) changed = true
                val elapsed = SystemClock.elapsedRealtime() - start
                if (previous != null && !differs(previous, next) &&
                    (changed || before == null || elapsed >= 390L)) break
            }
            last
        }
        if (!sameDisplay() || last == null) return false
        // A moving screen can still be observed but must not authorize a batch.
        stable = observed != null
        reference = last
        size = ShowerController.getVideoSize(id)
        return size != null
    }

    // Run only while the transport is waiting for the first text. No main-screen capture,
    // files, or image-pool entries. A cancelled candidate must not replace the reference.
    private suspend fun nextUpdate(): CodexScreenUpdate {
        val original = reference ?: throw IOException("Missing virtual frame")
        val dimensions = size ?: throw IOException("Missing virtual display size")
        while (true) {
            delay(160)
            if (paused()) continue
            if (!sameDisplay() || dimensions != ShowerController.getVideoSize(id)) {
                throw IOException("Virtual display changed during screen monitoring")
            }
            val next = sample() ?: continue
            if (!differs(original, next)) continue
            delay(100)
            val settled = sample() ?: continue
            if (paused() || differs(next, settled) || !differs(original, settled)) continue
            val url = encodeScreen(dimensions) ?: continue
            val verified = sample() ?: continue
            if (paused() || differs(settled, verified) || !sameDisplay() ||
                dimensions != ShowerController.getVideoSize(id)) continue
            return CodexScreenUpdate(url) { reference = verified }
        }
    }

    private suspend fun encodeScreen(dimensions: Pair<Int, Int>): String? = withContext(Dispatchers.Default) {
        val (w, h) = dimensions
        val scale = minOf(1280.0 / maxOf(w, h), prefs.getScreenshotScalePercent().coerceIn(1, 100) / 100.0)
        val width = (w * scale).toInt().coerceAtLeast(1)
        val height = (h * scale).toInt().coerceAtLeast(1)
        val colors = pixels(width, height) ?: return@withContext null
        val bitmap = Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
        try {
            val bytes = ByteArrayOutputStream()
            val quality = prefs.getScreenshotQuality().coerceIn(1, 90)
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) throw IOException("Virtual JPEG failed")
            "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun stillCurrent(): Boolean {
        val expected = reference ?: return false
        val now = withTimeoutOrNull(300L) { sample() } ?: return false
        return !paused() && sameDisplay() && size == ShowerController.getVideoSize(id) && !differs(expected, now)
    }

    // Match the whole envelope, not examples inside thinking or a partial streaming token.
    fun keys(text: String): List<Pair<Int, Int>>? {
        if (!allowsBatch) return null
        val trimmed = text.trim()
        val body = if (trimmed.startsWith("<think>")) trimmed.substringAfter("</think>", "").trim() else trimmed
        val points = batch.matchEntire(body)?.groupValues?.get(1) ?: return null
        return points.split(';').map { point ->
            val x = point.substringBefore(',').toInt()
            val y = point.substringAfter(',').toInt()
            if (y !in 520..959) return null
            x to y
        }
    }

    suspend fun tapKeys(points: List<Pair<Int, Int>>, checkPause: suspend () -> Unit): Int {
        val original = reference ?: return 0
        val dims = size ?: return 0
        val input = AgentDisplayInput(id, display)
        for ((index, point) in points.withIndex()) {
            if (index > 0) delay(120)
            checkPause()
            val frame = withTimeoutOrNull(250L) { sample() } ?: return index
            // The result area may change, but the keypad must still match the observed frame.
            if (differs(original, frame, if (index == 0) 0 else W * H / 2)) return index
            if (paused() || !sameDisplay() || dims != ShowerController.getVideoSize(id) || overlay.agentTargetPackage() != CALCULATOR) return index
            currentCoroutineContext().ensureActive()
            if (!input.tap(point.first * dims.first / 1000, point.second * dims.second / 1000)) return index
        }
        return points.size
    }

    private companion object {
        const val CALCULATOR = "com.miui.calculator"
        const val W = 64
        const val H = 96
        val batch = Regex("""<answer>\s*keys\(([0-9]{1,3},[0-9]{3}(?:;[0-9]{1,3},[0-9]{3}){1,7})\)\s*</answer>""")
    }
}
