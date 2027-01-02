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
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.util.OCRUtils
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    private val target: String?,
    task: String,
    private val paused: () -> Boolean,
) {
    private val prefs = DisplayPreferencesManager.getInstance(context)
    private val socket = CodexWebSocketTransport(UUID.randomUUID().toString(), ::nextUpdate)
    val request = CodexRequestSession(chatId = null, webSocket = socket)
    private val overlay = VirtualDisplayOverlay.getInstance(context, id)
    private val display = ShowerController.getDisplayId(id)?.takeIf { it > 0 }
    private val calculator = target == CALCULATOR
    private var awaitingSearch = !calculator && SearchTapGuard.searchTask(task)
    private val searchTaskText = task
    @Volatile private var observedHeader = emptyList<SearchTapGuard.Label>()
    private var fieldTapped = false
    private var feedback: String? = null
    fun consumeFeedback(): String? = feedback.also { feedback = null }
    val allowsBatch: Boolean get() = calculator && stable && reference != null && overlay.agentTargetPackage() == CALCULATOR
    @Volatile private var reference: IntArray? = null
    @Volatile private var motion: FrameMotion? = null
    private val frames = MutableSharedFlow<IntArray>()
    private var stable = false
    private var size: Pair<Int, Int>? = null

    fun close() = socket.retire()

    fun prompt(): String = if (!calculator) """
        Prefer one concise action. To focus a top search field with a visible right-hand Search
        button, use do(action="Tap", element=[x,y], role="search_field"). Aim inside the input
        on the same row, never at a left icon, promotion or submit button. Verify focus before
        typing. If no such field exists, do not guess a target.
        Only when the task explicitly says 搜索<query> or search for <query>, after focusing the field with
        a visible Search button, use do(action="Type", text="exact query", role="search_submit").
        This types and submits locally after verification. Verify results next. Never batch other actions.
    """.trimIndent() else """
        Launch com.miui.calculator before batching. Only on the visible Xiaomi calculator numeric keypad, arithmetic keys may be batched.
        Output one <answer>keys(x,y;x,y)</answer> with 2-8 actual key centers on the 0..999 grid,
        y=520..959. No other text inside answer. Never batch navigation, dialogs or sensitive actions.
        Verify the displayed result on the next screenshot. Otherwise use the normal single action.
    """.trimIndent()

    fun sameDisplay() = display != null && ShowerController.getDisplayId(id) == display

    // Sample only a thumbnail locally. PixelCopy owns the bitmap until its callback runs.
    private suspend fun sample(): IntArray? {
        val bitmap = capture(W, H) ?: return null
        return try {
            IntArray(W * H).also { bitmap.getPixels(it, 0, W, 0, 0, W, H) }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun capture(width: Int, height: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < 26) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val copied = withContext(Dispatchers.Main.immediate) {
            if (!sameDisplay()) return@withContext false
            val surface = overlay.agentSurface()?.takeIf { it.isValid } ?: return@withContext false
            suspendCancellableCoroutine<Boolean> { continuation ->
                try {
                    PixelCopy.request(surface, bitmap, { status ->
                        if (!continuation.isActive) bitmap.recycle()
                        continuation.resume(status == PixelCopy.SUCCESS)
                    }, Handler(Looper.getMainLooper()))
                } catch (_: IllegalArgumentException) {
                    continuation.resume(false)
                }
            }
        }
        if (copied) return bitmap
        bitmap.recycle()
        return null
    }

    private fun differs(a: IntArray, b: IntArray, start: Int = 0): Boolean {
        var changed = 0
        for (i in start until a.size) {
            if (FrameMotion.changed(a[i], b[i])) {
                changed++
                if (changed >= 10) return true
            }
        }
        return false
    }

    // Wait for a changed frame to settle; bound waiting for static screens and animations.
    suspend fun awaitKeyframe(): Boolean {
        val before = reference
        val history = if (!calculator && !target.isNullOrBlank()) FrameMotion() else null
        val start = SystemClock.elapsedRealtime()
        var last: IntArray? = null
        var changed = false
        val observed = withTimeoutOrNull(if (size == null) 1800L else 650L) {
            while (sameDisplay()) {
                delay(65)
                val next = sample() ?: continue
                val previous = last
                if (previous != null) history?.observe(previous, next)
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
        motion = history
        reference = last
        size = ShowerController.getVideoSize(id)
        return size != null
    }

    // Send the decoder bitmap directly to the image pool. Avoid a PNG round trip on Main.
    suspend fun registerFrame(save: (Bitmap) -> String?): String? = withContext(Dispatchers.Default) {
        val dims = size ?: return@withContext null
        if (paused() || !sameDisplay() || dims != ShowerController.getVideoSize(id)) return@withContext null
        val totalStart = SystemClock.elapsedRealtime()
        val captureStart = totalStart
        val bitmap = capture(dims.first, dims.second) ?: return@withContext null
        val captureMs = SystemClock.elapsedRealtime() - captureStart
        try {
            if (!sameDisplay() || dims != ShowerController.getVideoSize(id)) return@withContext null
            val ocrStart = SystemClock.elapsedRealtime()
            val runOcr = awaitingSearch && target != null && overlay.agentTargetPackage() == target
            observedHeader = if (runOcr) readHeader(bitmap, dims.first, dims.second) else emptyList()
            val ocrMs = if (runOcr) SystemClock.elapsedRealtime() - ocrStart else 0L
            val saveStart = SystemClock.elapsedRealtime()
            val link = save(bitmap)
            val saveMs = SystemClock.elapsedRealtime() - saveStart
            val totalMs = SystemClock.elapsedRealtime() - totalStart
            AppLogger.d(
                "VirtualAgentSession",
                "[$id] registerFrame(${dims.first}x${dims.second}): capture=${captureMs}ms ocr=${ocrMs}ms(ran=$runOcr) save=${saveMs}ms total=${totalMs}ms"
            )
            link
        } finally {
            bitmap.recycle()
        }
    }

    // Share a single thumbnail stream with the transport. Keep learning during text output,
    // then join the observer before validation so a candidate cannot train its own guard.
    suspend fun duringInference(read: suspend () -> Unit) = coroutineScope {
        val observer = launch(Dispatchers.Default) {
            var previous: IntArray? = null
            var activeHistory = motion
            while (true) {
                delay(125)
                if (!sameDisplay() || size != ShowerController.getVideoSize(id)) {
                    throw IOException("Virtual display changed during inference")
                }
                if (paused()) {
                    previous = null
                    continue
                }
                val next = sample() ?: continue
                val history = motion
                if (history === activeHistory) previous?.let { history?.observe(it, next) }
                activeHistory = history
                previous = next
                frames.emit(next)
            }
        }
        try {
            read()
        } finally {
            observer.cancel()
        }
    }

    private suspend fun nextUpdate(): CodexScreenUpdate {
        val original = reference ?: throw IOException("Missing virtual frame")
        val dimensions = size ?: throw IOException("Missing virtual display size")
        while (true) {
            val next = frames.first()
            if (paused()) continue
            if (!sameDisplay() || dimensions != ShowerController.getVideoSize(id)) {
                throw IOException("Virtual display changed during screen monitoring")
            }
            if (!differs(original, next)) continue
            val settled = frames.first()
            if (paused() || differs(next, settled) || !differs(original, settled)) continue
            val url = encodeScreen(dimensions) ?: continue
            val verified = sample() ?: continue
            if (paused() || differs(settled, verified) || !sameDisplay() ||
                dimensions != ShowerController.getVideoSize(id)) continue
            return CodexScreenUpdate(url) {
                motion = if (calculator || target.isNullOrBlank()) null else FrameMotion()
                observedHeader = emptyList()
                reference = verified
                AppLogger.d("PhoneAgent", "[$id] updated frame queued for inference")
            }
        }
    }

    private suspend fun encodeScreen(dimensions: Pair<Int, Int>): String? = withContext(Dispatchers.Default) {
        val (w, h) = dimensions
        val scale = minOf(1280.0 / maxOf(w, h), prefs.getScreenshotScalePercent().coerceIn(1, 100) / 100.0)
        val width = (w * scale).toInt().coerceAtLeast(1)
        val height = (h * scale).toInt().coerceAtLeast(1)
        val bitmap = capture(width, height) ?: return@withContext null
        try {
            val bytes = ByteArrayOutputStream()
            val quality = prefs.getScreenshotQuality().coerceIn(1, 90)
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) throw IOException("Virtual JPEG failed")
            "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }

    // Re-sample transient key highlights, never retry an input or adopt a changed screen.
    private suspend fun matchesReference(
        expected: IntArray, keypadOnly: Boolean, point: Pair<Int, Int>? = null,
        searchLabels: List<SearchTapGuard.Label>? = null
    ): Boolean {
        var reason = "timeout"
        val matched = withTimeoutOrNull(if (keypadOnly) 550L else 300L) {
            val history = motion
            var previousLocal = false
            var recovering = false
            var previousMatch = false
            repeat(if (keypadOnly) 10 else 4) { attempt ->
                if (attempt > 0) delay(if (keypadOnly) 45L else 65L)
                if (paused() || !sameDisplay() || size != ShowerController.getVideoSize(id)) {
                    reason = "paused or display changed"
                    return@withTimeoutOrNull false
                }
                val frame = sample()
                val matches = frame != null && !differs(expected, frame, if (keypadOnly) W * H / 2 else 0)
                val local = point?.takeIf { it.second in 30..899 && overlay.agentTargetPackage() == target }
                val strict = if (local != null && frame != null) history?.check(expected, frame, local) else null
                val masked = if (strict == "target changed" && searchLabels != null && local != null && frame != null) {
                    val anchor = SearchTapGuard.button(searchLabels)
                    if (awaitingSearch) SearchRoute.normalize(expected, frame, local, observedHeader, searchLabels)
                    else if (anchor != null) SearchTapGuard.withoutRotatingText(expected, frame, local, anchor) else null
                } else null
                val problem = if (masked != null && local != null && history != null) {
                    history.check(expected, masked, local)
                } else strict
                if (matches && strict == null && (!recovering || previousMatch)) return@withTimeoutOrNull true
                val accepted = local != null && history != null && frame != null && problem == null
                if (accepted && previousLocal) {
                    AppLogger.d("PhoneAgent", "[$id] stable across two samples; searchStructure=${masked != null}")
                    return@withTimeoutOrNull true
                }
                previousLocal = accepted
                reason = when {
                    frame == null -> "capture unavailable"
                    problem != null -> problem
                    matches || accepted -> "unconfirmed recovery"
                    else -> "frame changed"
                }
                previousMatch = matches && strict == null
                recovering = true
            }
            false
        } == true
        if (!matched) AppLogger.d("PhoneAgent", "[$id] frame guard: $reason, keypadOnly=$keypadOnly")
        return matched && !paused() && sameDisplay() && size == ShowerController.getVideoSize(id)
    }

    // OCR only the virtual header. Do not record recognized text or fall back to display 0.
    private fun validTarget() = !paused() && sameDisplay() && target != null &&
        overlay.agentTargetPackage() == target && size == ShowerController.getVideoSize(id)

    private suspend fun currentHeader(): List<SearchTapGuard.Label> = withContext(Dispatchers.Default) {
        val dims = size ?: return@withContext emptyList<SearchTapGuard.Label>()
        if (!validTarget()) return@withContext emptyList<SearchTapGuard.Label>()
        val frame = capture(dims.first, dims.second) ?: return@withContext emptyList<SearchTapGuard.Label>()
        try { readHeader(frame, dims.first, dims.second) } finally { frame.recycle() }
    }

    private suspend fun readHeader(frame: Bitmap, w: Int, h: Int): List<SearchTapGuard.Label> {
        if (h < 3) return emptyList()
        val header = Bitmap.createBitmap(frame, 0, 0, w, h / 3)
        // ML Kit may still own its input after coroutine cancellation.
        val result = OCRUtils.recognizeTextFromBitmap(header, OCRUtils.Language.CHINESE)
        currentCoroutineContext().ensureActive()
        header.recycle()
        if (result !is OCRUtils.OCRResult.Success) return emptyList()
        fun label(text: String, box: android.graphics.Rect) = SearchTapGuard.Label(
            text, box.left * 1000 / w, box.top * 1000 / h, box.right * 1000 / w, box.bottom * 1000 / h
        )
        val labels = result.getTextBlocks().flatMap { it.lines }.flatMap { line ->
            val text = line.text.replace(" ", "")
            val bounds = line.boundingBox
            if (bounds != null && SearchTapGuard.isButton(text)) listOf(label(text, bounds))
            else if (bounds != null && line.elements.none { SearchTapGuard.isButton(it.text) } &&
                !text.contains("搜索") && !SearchTapGuard.isRisk(text)) listOf(label(line.text, bounds))
            else line.elements.mapNotNull { item -> item.boundingBox?.let { label(item.text, it) } } +
                listOfNotNull(bounds?.let { label(line.text, it) }.takeIf { SearchTapGuard.isRisk(text) })
        }
        return labels
    }

    fun readyToSubmit() = validTarget()

    fun canChain(query: String) = fieldTapped && awaitingSearch && validTarget() &&
        SearchRoute.requested(searchTaskText, query) && SearchTapGuard.button(observedHeader) != null

    suspend fun verifiedSubmit(query: String): ParsedAgentAction? {
        val initial = SearchTapGuard.button(observedHeader) ?: return null
        var previous: SearchTapGuard.Label? = null
        repeat(3) {
            delay(95)
            if (!validTarget()) return null
            val start = sample() ?: return null
            val button = SearchRoute.submit(currentHeader(), query)
            val end = sample() ?: return null
            if (!validTarget()) return null
            if (button == null || !SearchRoute.sameButton(initial, button) ||
                (0 until 64 * 32).any { FrameMotion.changed(start[it], end[it]) }) {
                previous = null
            } else {
                if (previous?.let { SearchRoute.sameButton(it, button) } == true) {
                    val x = (button.left + button.right) / 2
                    val y = (button.top + button.bottom) / 2
                    return ParsedAgentAction("do", "Tap", mapOf("element" to "$x,$y"))
                }
                previous = button
            }
        }
        return null
    }

    suspend fun stillCurrent(action: ParsedAgentAction): Boolean {
        val expected = reference ?: return false
        val tap = action.metadata == "do" && action.actionName == "Tap"
        val point = if (tap) FrameMotion.point(action.fields["element"].orEmpty()) ?: return false else null
        val searchField = point != null && !calculator && (action.fields["role"] == "search_field" ||
            (awaitingSearch && point.second <= 260))
        val evidence = if (searchField) currentHeader() else null
        if (point != null && evidence != null) {
            val reason = SearchTapGuard.rejection(point, evidence)
            if (reason != null) {
                AppLogger.d("PhoneAgent", "[$id] search tap blocked: $reason")
                feedback = "No tap executed ($reason). Verify the input row and choose its interior, not an icon."
                return false
            }
        }
        if (searchField && !validTarget()) return false
        val local = point?.takeIf { motion != null && overlay.agentTargetPackage() == target }
        val ok = matchesReference(expected, keypadOnly = false, point = local, searchLabels = evidence) &&
            (local == null || overlay.agentTargetPackage() == target)
        if (searchField && !validTarget()) return false
        fieldTapped = ok && searchField
        if (ok && action.actionName == "Type") awaitingSearch = false
        if (ok && searchField) AppLogger.d("PhoneAgent", "[$id] validated tap grid=$point video=$size search=$searchField")
        if (!ok) AppLogger.d("PhoneAgent", "[$id] discarded: tap=$tap local=${local != null}")
        return ok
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
        var previousStart = 0L
        for ((index, point) in points.withIndex()) {
            // Include shell round-trip in pacing, but always allow a post-input render window.
            if (index > 0) {
                val elapsed = SystemClock.elapsedRealtime() - previousStart
                delay((120L - elapsed).coerceAtLeast(75L))
            }
            checkPause()
            // Only the result area is allowed to change after a successful key.
            if (!matchesReference(original, keypadOnly = index > 0)) return index
            if (overlay.agentTargetPackage() != CALCULATOR) {
                AppLogger.d("PhoneAgent", "[$id] batch stopped: target changed at $index")
                return index
            }
            currentCoroutineContext().ensureActive()
            val start = SystemClock.elapsedRealtime()
            val interval = if (index == 0) 0L else start - previousStart
            previousStart = start
            if (!input.tap(point.first * dims.first / 1000, point.second * dims.second / 1000)) {
                AppLogger.d("PhoneAgent", "[$id] batch stopped: input failed at $index")
                return index
            }
            val inputMs = SystemClock.elapsedRealtime() - start
            AppLogger.d("PhoneAgent", "[$id] key=${index + 1}/${points.size} intervalMs=$interval inputMs=$inputMs")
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
