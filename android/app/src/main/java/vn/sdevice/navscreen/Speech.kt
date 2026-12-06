package vn.sdevice.navscreen

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Đọc lời nhắc bằng giọng tiếng Việt của điện thoại (TextToSpeech), phát qua loa/tai nghe/Bluetooth xe như app chỉ đường. */
object Speech {
    /** Rỗng = bình thường; có chữ = lý do không đọc được (hiển thị ở tab Màn hình). */
    val problem = MutableStateFlow("")

    private var tts: TextToSpeech? = null
    private var ready = false
    private var am: AudioManager? = null
    private var focus: AudioFocusRequest? = null
    private val pending = ArrayList<Pair<String, Boolean>>()
    private var seq = 0
    private val synthWait = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    fun init(ctx: Context) {
        if (tts != null) return
        val app = ctx.applicationContext
        am = app.getSystemService(AudioManager::class.java)
        tts = TextToSpeech(app) { st ->
            val t = tts
            if (st != TextToSpeech.SUCCESS || t == null) { problem.value = "Điện thoại chưa có bộ đọc giọng nói (Text-to-speech)"; return@TextToSpeech }
            val r = t.setLanguage(Locale("vi", "VN"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                problem.value = "Chưa có giọng tiếng Việt: vào Cài đặt > Ngôn ngữ > Chuyển văn bản thành giọng nói, cài dữ liệu giọng Tiếng Việt"
            } else problem.value = ""
            t.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { utteranceId?.let { synthWait.remove(it)?.complete(true) }; release() }
                @Deprecated("Cần cho Android cũ") override fun onError(utteranceId: String?) { utteranceId?.let { synthWait.remove(it)?.complete(false) }; release() }
            })
            ready = true
            synchronized(pending) { pending.forEach { (s, u) -> say(s, u) }; pending.clear() }
        }
    }

    /** [urgent] = true: ngắt câu đang đọc (cảnh báo quá tốc độ/camera); false: xếp hàng sau câu đang đọc. */
    fun speak(text: String, urgent: Boolean) {
        if (!ready) { synchronized(pending) { if (pending.size < 3) pending.add(text to urgent) }; return }
        say(text, urgent)
    }

    /** Tổng hợp [text] thành tệp WAV (không phát ra loa điện thoại). null nếu chưa có giọng/lỗi/quá thời gian. */
    suspend fun synth(ctx: Context, text: String): ByteArray? {
        val t = tts ?: return null
        if (!ready || problem.value.isNotEmpty()) return null
        val id = "syn${seq++}"
        val f = File(ctx.applicationContext.cacheDir, "$id.wav")
        val done = CompletableDeferred<Boolean>()
        synthWait[id] = done
        if (t.synthesizeToFile(text, null, f, id) != TextToSpeech.SUCCESS) { synthWait.remove(id); return null }
        val ok = withTimeoutOrNull(6000) { done.await() } ?: false
        synthWait.remove(id)
        val bytes = if (ok && f.exists()) f.readBytes() else null
        f.delete()
        return bytes
    }

    private fun say(text: String, urgent: Boolean) {
        val t = tts ?: return
        acquire()
        t.speak(text, if (urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "nav${seq++}")
    }

    private fun acquire() {
        val a = am ?: return
        if (focus != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .build()
        if (a.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = req
    }

    private fun release() {
        if (tts?.isSpeaking == true) return
        val f = focus ?: return
        am?.abandonAudioFocusRequest(f)
        focus = null
    }

    fun shutdown() {
        tts?.stop(); tts?.shutdown(); tts = null; ready = false
        focus?.let { am?.abandonAudioFocusRequest(it) }; focus = null
    }
}
