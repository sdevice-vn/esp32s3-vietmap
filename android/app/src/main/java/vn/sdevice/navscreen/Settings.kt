package vn.sdevice.navscreen

import android.content.Context

/** Tuỳ chọn nhỏ của app (bật/tắt giọng nói). */
object Settings {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("nav_settings", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        NavHub.voice.value = prefs(ctx).getBoolean("voice", true)
    }

    fun setVoice(ctx: Context, on: Boolean) {
        NavHub.voice.value = on
        prefs(ctx).edit().putBoolean("voice", on).apply()
    }
}
