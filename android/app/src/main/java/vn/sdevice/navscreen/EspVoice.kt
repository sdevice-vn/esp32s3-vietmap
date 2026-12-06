package vn.sdevice.navscreen

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Đưa lời nhắc ra loa của màn hình ESP32: giọng đọc tiếng Việt của điện thoại -> 16 kHz -> ADPCM -> các gói BLE.
 * Gói được gửi nhanh hơn thời gian thực ~15% sau khi đệm trước ~12 gói; màn hình tự phát khi đủ đệm.
 */
class EspVoice(private val ctx: Context, private val scope: CoroutineScope, private val ble: BleLink) {
    private val queue = Channel<Say>(Channel.UNLIMITED)
    private val epoch = AtomicInteger(0)
    private var clipId = 0

    /** Bộ nhớ đệm các câu đã tổng hợp (câu "Sau 200 mét, rẽ phải vào…" lặp lại khi tính lại đường). */
    private val cache = object : LinkedHashMap<String, List<Adpcm.Block>>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Adpcm.Block>>?) = size > 40
    }

    fun start() {
        scope.launch { for (s in queue) { try { play(s) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { NavHub.voiceStatus.value = "Lỗi phát giọng: ${e.message}" } } }
    }

    /** Khẩn: bỏ mọi câu đang gửi/đang chờ rồi phát ngay. */
    fun say(s: Say) {
        if (s.urgent) { epoch.incrementAndGet(); while (queue.tryReceive().isSuccess) { /* bỏ các câu đang chờ */ } }
        queue.trySend(s)
    }

    private suspend fun blocksFor(text: String, nibBytes: Int): List<Adpcm.Block>? {
        val key = "$nibBytes|$text"
        synchronized(cache) { cache[key] }?.let { return it }
        val wav = Speech.synth(ctx, text) ?: return null
        val (rate, pcm) = Wav.parse(wav) ?: return null
        var pcm16 = Wav.normalize(Wav.to16k(pcm, rate))
        if (pcm16.size > MAX_SAMPLES) pcm16 = pcm16.copyOf(MAX_SAMPLES)
        val blocks = Adpcm.encode(pcm16, nibBytes)
        synchronized(cache) { cache[key] = blocks }
        return blocks
    }

    private suspend fun play(s: Say) {
        val my = epoch.get()                         // say() tăng epoch TRƯỚC khi xếp câu khẩn, nên câu khẩn luôn lấy được epoch mới nhất
        val nib = (ble.payload - AudioFrames.HEADER).coerceIn(20, 175)
        val blocks = blocksFor(s.text, nib)
        if (blocks == null) { NavHub.voiceStatus.value = "Không tổng hợp được giọng (kiểm tra giọng tiếng Việt)"; return }
        if (epoch.get() != my) return                // có câu khẩn mới đến trong lúc tổng hợp: câu này đã bị thay thế

        val id = (clipId++) and 255
        val blockMs = (1 + 2 * nib) * 1000.0 / Adpcm.RATE
        if (!ble.sendAudio(AudioFrames.start(id, s.urgent))) { NavHub.voiceStatus.value = "Gửi giọng sang màn hình thất bại"; return }
        val t0 = SystemClock.elapsedRealtime()
        for ((i, b) in blocks.withIndex()) {
            if (epoch.get() != my) return           // có câu khẩn mới: dừng gửi
            if (!ble.sendAudio(AudioFrames.data(id, i, b))) { NavHub.voiceStatus.value = "Gửi giọng sang màn hình thất bại"; return }
            if (i >= PREFILL) {
                val due = t0 + ((i - PREFILL + 1) * blockMs / PACE).toLong()
                val wait = due - SystemClock.elapsedRealtime()
                if (wait > 0) delay(wait)
            }
        }
        ble.sendAudio(AudioFrames.end(id))
        NavHub.voiceStatus.value = ""
        // chờ màn hình phát xong rồi mới gửi câu kế tiếp (câu khẩn đến thì thôi chờ)
        val total = (blocks.size * blockMs).toLong() + 250
        val until = t0 + total
        while (SystemClock.elapsedRealtime() < until && epoch.get() == my) delay(40)
    }

    private companion object {
        const val PREFILL = 12
        const val PACE = 1.15
        const val MAX_SAMPLES = Adpcm.RATE * 9       // một câu tối đa 9 giây
    }
}
