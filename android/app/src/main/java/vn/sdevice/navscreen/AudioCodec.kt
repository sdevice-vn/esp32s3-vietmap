package vn.sdevice.navscreen

import kotlin.math.abs
import kotlin.math.max

/*
 * Âm thanh gửi sang màn hình ESP32: KHÔNG phụ thuộc Android (kiểm thử được trên JVM).
 * Giọng đọc của điện thoại (WAV 16 bit) -> mono 16 kHz -> IMA ADPCM 4 bit (≈ 8 KB/s) -> các gói BLE độc lập.
 * Mỗi gói tự mang trạng thái bộ dự đoán nên mất một gói chỉ mất ~22 ms tiếng, không hỏng phần sau.
 */
object Adpcm {
    const val RATE = 16000
    private val STEP = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143,
        157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552,
        1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487,
        12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
    )
    private val IDX = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

    /** Một khối: mẫu đầu = [pred] (không nén), kế đó 2 mẫu mỗi byte (nibble thấp trước). Số mẫu = 1 + 2 * nib.size. */
    class Block(val pred: Int, val index: Int, val nib: ByteArray)

    fun encode(pcm: ShortArray, nibBytes: Int): List<Block> {
        val per = 1 + 2 * nibBytes
        val out = ArrayList<Block>()
        var index = 0
        var i = 0
        while (i < pcm.size) {
            var pred = pcm[i].toInt()
            val startIndex = index
            val nib = ByteArray(nibBytes)
            for (k in 0 until 2 * nibBytes) {
                val s = if (i + 1 + k < pcm.size) pcm[i + 1 + k].toInt() else pcm[pcm.size - 1].toInt()
                var diff = s - pred
                var code = 0
                if (diff < 0) { code = 8; diff = -diff }
                var step = STEP[index]
                var vp = step shr 3
                if (diff >= step) { code = code or 4; diff -= step; vp += step }
                step = step shr 1
                if (diff >= step) { code = code or 2; diff -= step; vp += step }
                step = step shr 1
                if (diff >= step) { code = code or 1; vp += step }
                pred = (if (code and 8 != 0) pred - vp else pred + vp).coerceIn(-32768, 32767)
                index = (index + IDX[code and 7]).coerceIn(0, 88)
                val b = k shr 1
                nib[b] = if (k and 1 == 0) (nib[b].toInt() or code).toByte() else (nib[b].toInt() or (code shl 4)).toByte()
            }
            out.add(Block(pcm[i].toInt(), startIndex, nib))
            i += per
        }
        return out
    }

    fun decode(b: Block): ShortArray {
        val out = ShortArray(1 + 2 * b.nib.size)
        var pred = b.pred
        var index = b.index
        out[0] = pred.toShort()
        var o = 1
        for (byte in b.nib) {
            for (half in 0..1) {
                val code = if (half == 0) byte.toInt() and 15 else (byte.toInt() shr 4) and 15
                val step = STEP[index]
                var vp = step shr 3
                if (code and 4 != 0) vp += step
                if (code and 2 != 0) vp += step shr 1
                if (code and 1 != 0) vp += step shr 2
                pred = (if (code and 8 != 0) pred - vp else pred + vp).coerceIn(-32768, 32767)
                index = (index + IDX[code and 7]).coerceIn(0, 88)
                out[o++] = pred.toShort()
            }
        }
        return out
    }
}

object Wav {
    /** Đọc WAV PCM 16 bit (mono hoặc stereo -> trộn mono). Trả (tần số, mẫu) hoặc null nếu không đúng định dạng. */
    fun parse(b: ByteArray): Pair<Int, ShortArray>? {
        if (b.size < 44 || String(b, 0, 4, Charsets.ISO_8859_1) != "RIFF" || String(b, 8, 4, Charsets.ISO_8859_1) != "WAVE") return null
        fun u16(o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)
        fun u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)
        var p = 12
        var ch = 0; var rate = 0; var bits = 0
        while (p + 8 <= b.size) {
            val id = String(b, p, 4, Charsets.ISO_8859_1)
            var len = u32(p + 4)
            if (id == "fmt ") {
                if (u16(p + 8) != 1) return null                    // chỉ PCM
                ch = u16(p + 10); rate = u32(p + 12).toInt(); bits = u16(p + 22)
            } else if (id == "data") {
                if (ch !in 1..2 || bits != 16 || rate <= 0) return null
                val start = p + 8
                if (len == 0L || start + len > b.size) len = (b.size - start).toLong()   // tiêu đề chưa cập nhật kích thước
                val frames = (len / (2 * ch)).toInt()
                val out = ShortArray(frames)
                for (i in 0 until frames) {
                    var sum = 0
                    for (c in 0 until ch) { val o = start + (i * ch + c) * 2; sum += (u16(o) shl 16) shr 16 }
                    out[i] = (sum / ch).toShort()
                }
                return rate to out
            }
            p += 8 + len.toInt() + (len.toInt() and 1)
        }
        return null
    }

    /** Đổi về 16 kHz: hạ tần số bằng trung bình theo cửa sổ (lọc thô chống méo), nâng tần số bằng nội suy tuyến tính. */
    fun to16k(pcm: ShortArray, rate: Int): ShortArray {
        if (rate == Adpcm.RATE || pcm.isEmpty()) return pcm
        val ratio = rate.toDouble() / Adpcm.RATE
        val n = (pcm.size / ratio).toInt()
        val out = ShortArray(n)
        for (i in 0 until n) {
            val pos = i * ratio
            if (ratio > 1.0) {
                val lo = max(0, (pos - ratio / 2).toInt()); val hi = minOf(pcm.size - 1, (pos + ratio / 2).toInt())
                var s = 0L
                for (k in lo..hi) s += pcm[k]
                out[i] = (s / (hi - lo + 1)).toShort()
            } else {
                val k = pos.toInt(); val f = pos - k
                val a = pcm[k].toInt(); val c = pcm[minOf(k + 1, pcm.size - 1)].toInt()
                out[i] = (a + (c - a) * f).toInt().toShort()
            }
        }
        return out
    }

    /** Khuếch đại để đỉnh đạt ~90% (loa nhỏ trên màn hình cần tiếng to), tối đa [maxGain] lần. */
    fun normalize(pcm: ShortArray, maxGain: Double = 6.0): ShortArray {
        var peak = 0
        for (s in pcm) peak = max(peak, abs(s.toInt()))
        if (peak < 200) return pcm
        val g = minOf(maxGain, 0.9 * 32767 / peak)
        return ShortArray(pcm.size) { (pcm[it] * g).toInt().coerceIn(-32768, 32767).toShort() }
    }
}

/** Khung gói trên characteristic âm thanh (5c1a0003-…). Mọi số nhiều byte theo little-endian. */
object AudioFrames {
    const val START = 1; const val DATA = 2; const val END = 3
    const val HEADER = 7        // type, id, seq(2), pred(2), index

    /** [urgent]: yêu cầu màn hình bỏ đoạn đang phát/đang chờ để phát ngay. Tần số luôn 16 kHz. */
    fun start(id: Int, urgent: Boolean) = byteArrayOf(START.toByte(), id.toByte(), (if (urgent) 1 else 0).toByte(),
        (Adpcm.RATE and 255).toByte(), (Adpcm.RATE shr 8).toByte())

    fun data(id: Int, seq: Int, b: Adpcm.Block): ByteArray {
        val o = ByteArray(HEADER + b.nib.size)
        o[0] = DATA.toByte(); o[1] = id.toByte(); o[2] = seq.toByte(); o[3] = (seq shr 8).toByte()
        o[4] = b.pred.toByte(); o[5] = (b.pred shr 8).toByte(); o[6] = b.index.toByte()
        System.arraycopy(b.nib, 0, o, HEADER, b.nib.size)
        return o
    }

    fun end(id: Int) = byteArrayOf(END.toByte(), id.toByte())
}
