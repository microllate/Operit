package com.ai.assistance.operit.api.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.text.TextUtils
import com.ai.assistance.operit.util.AppLogger
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlin.math.roundToInt

internal class EdgeVoiceProvider(
    private val context: Context,
    private val endpoint: String,
    private val speechRate: Float,
    private val pitch: Float,
) : VoiceService {
    companion object {
        const val DEFAULT_ENDPOINT = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
        private const val TAG = "EdgeVoiceProvider"
        private const val CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        private const val EDGE_VERSION = "143.0.3650.75"
        private const val MAX_TEXT_BYTES = 4_096
        private const val MAX_AUDIO_BYTES = 16 * 1024 * 1024
        private val sentenceBreaks = listOf('。', '！', '？', '\n', ' ').map(Char::code)
        private val voice = VoiceService.Voice("zh-CN-XiaoxiaoNeural", "晓晓", "zh-CN", "FEMALE")
        private val client = OkHttpClient.Builder().followRedirects(false).build()
    }

    private val url = endpoint.takeIf { it.startsWith("wss://") }
        ?.replaceFirst("wss://", "https://")?.toHttpUrlOrNull()
        ?.takeIf { it.username.isEmpty() && it.password.isEmpty() && it.fragment == null }
    private val playback = QueuedTtsPlayback(TAG, ::audioUsage, ::prepareAudio)

    override val isInitialized get() = url != null
    private fun audioUsage(): Int =
        if (context.getSystemService(AudioManager::class.java)?.mode == AudioManager.MODE_IN_COMMUNICATION) {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
            AudioAttributes.USAGE_MEDIA
        }

    override val isSpeaking get() = playback.isSpeaking
    override val speakingStateFlow get() = playback.speakingStateFlow

    override suspend fun initialize() = isInitialized
    override suspend fun stop() = playback.stop()
    override suspend fun pause() = playback.pause()
    override suspend fun resume() = playback.resume()
    override fun shutdown() = playback.shutdown()
    override suspend fun getAvailableVoices() = listOf(voice)
    override suspend fun setVoice(voiceId: String) = voiceId == voice.id

    override suspend fun speak(
        text: String,
        interrupt: Boolean,
        rate: Float?,
        pitch: Float?,
        extraParams: Map<String, String>,
    ) = isInitialized && text.isNotBlank() && playback.speak(text, interrupt, rate, pitch, extraParams)

    private suspend fun prepareAudio(request: QueuedTtsPlayback.Request): File {
        val file = File.createTempFile("edge-tts-", ".mp3", context.cacheDir)
        var ready = false
        try {
            file.outputStream().buffered().use { output ->
                val text = request.text.filter { it >= ' ' || it == '\n' || it == '\t' || it == '\r' }
                var start = 0
                while (start < text.length) {
                    val end = sectionEnd(text, start)
                    val section = text.substring(start, end).trim()
                    if (section.isNotEmpty()) {
                        synthesize(section, request.rate ?: speechRate, request.pitch ?: pitch, output)
                    }
                    start = end
                }
            }
            check(file.length() > 0) { "Edge TTS returned no audio" }
            ready = true
            return file
        } finally {
            if (!ready) file.delete()
        }
    }

    private fun sectionEnd(text: String, start: Int): Int {
        var end = start
        var bytes = 0
        var boundary = start
        while (end < text.length) {
            val point = text.codePointAt(end)
            // Count the UTF-8 bytes after XML escaping, without splitting a code point.
            val width = when (point) {
                '&'.code -> 5
                '<'.code, '>'.code -> 4
                '\''.code -> 5
                '"'.code -> 6
                in 0..0x7f -> 1
                in 0x80..0x7ff -> 2
                in 0x800..0xffff -> 3
                else -> 4
            }
            if (bytes + width > MAX_TEXT_BYTES) break
            bytes += width
            end += Character.charCount(point)
            if (point in sentenceBreaks && bytes >= MAX_TEXT_BYTES / 2) boundary = end
        }
        return if (end < text.length && boundary > start) boundary else end
    }

    private suspend fun synthesize(text: String, rate: Float, pitch: Float, output: OutputStream) {
        val requestUrl = checkNotNull(url).newBuilder()
            .setQueryParameter("TrustedClientToken", CLIENT_TOKEN)
            .setQueryParameter("ConnectionId", requestId())
            .setQueryParameter("Sec-MS-GEC", EdgeSpeechHandshake.verification(CLIENT_TOKEN, System.currentTimeMillis() / 1000))
            .setQueryParameter("Sec-MS-GEC-Version", "2-$EDGE_VERSION")
            .build()
        val request = Request.Builder().url(requestUrl)
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("Cookie", "muid=${requestId().uppercase(Locale.ROOT)};")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0")
            .build()
        val done = CompletableDeferred<ByteArray>()
        val audio = java.io.ByteArrayOutputStream()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val timestamp = SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }.format(Date()) + " GMT+0000 (Coordinated Universal Time)"
                val config = """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}"""
                val ratePercent = ((rate.coerceIn(0.25f, 4f) - 1) * 100).roundToInt()
                val pitchHz = ((pitch.coerceIn(0.5f, 2f) - 1) * 50).roundToInt()
                val prosody = String.format(Locale.ROOT, "rate='%+d%%' pitch='%+dHz' volume='+0%%'", ratePercent, pitchHz)
                val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'>" +
                    "<voice name='Microsoft Server Speech Text to Speech Voice (zh-CN, XiaoxiaoNeural)'>" +
                    "<prosody $prosody>${TextUtils.htmlEncode(text)}</prosody></voice></speak>"
                if (!webSocket.send("X-Timestamp:$timestamp\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n$config\r\n") ||
                    !webSocket.send("X-RequestId:${requestId()}\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:${timestamp}Z\r\nPath:ssml\r\n\r\n$ssml")
                ) {
                    done.completeExceptionally(IllegalStateException("Unable to send Edge TTS request"))
                }
            }

            override fun onMessage(webSocket: WebSocket, message: String) {
                if (message.substringBefore("\r\n\r\n").lineSequence().any { it.equals("Path:turn.end", true) }) {
                    if (audio.size() > 0) done.complete(audio.toByteArray())
                    else done.completeExceptionally(IllegalStateException("Edge TTS returned no audio"))
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (bytes.size < 2) return
                val headerSize = ((bytes[0].toInt() and 255) shl 8) or (bytes[1].toInt() and 255)
                val payloadStart = headerSize + 2
                if (payloadStart >= bytes.size) return
                val headers = bytes.substring(2, payloadStart).utf8()
                if (headers.lineSequence().any { it.equals("Path:audio", true) }) {
                    if (audio.size() + bytes.size - payloadStart > MAX_AUDIO_BYTES) {
                        done.completeExceptionally(IllegalStateException("Edge TTS audio exceeded the size limit"))
                        webSocket.cancel()
                        return
                    }
                    audio.write(bytes.substring(payloadStart).toByteArray())
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                done.completeExceptionally(IllegalStateException("Edge TTS closed before completing ($code)"))
                webSocket.close(1000, null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                AppLogger.w(TAG, "Edge TTS connection failed, status=${response?.code}")
                done.completeExceptionally(IllegalStateException("Edge TTS connection failed (${response?.code ?: t.javaClass.simpleName})"))
                response?.close()
            }
        })
        try {
            val bytes = withTimeoutOrNull(60_000L) { done.await() }
                ?: error("Edge TTS synthesis timed out")
            output.write(bytes)
        } finally {
            socket.cancel()
        }
    }

    private fun requestId(): String = UUID.randomUUID().toString().replace("-", "")
}
