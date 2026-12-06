package vn.sdevice.navscreen

import android.content.Context

/** Tuỳ chọn nhỏ của app (bật/tắt giọng nói). */
object Settings {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("nav_settings", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        NavHub.voice.value = prefs(ctx).getBoolean("voice", true)
        NavHub.voiceRoute.value = prefs(ctx).getInt("route", 1).coerceIn(0, 2)
        NavHub.espVolume.value = prefs(ctx).getInt("vol", 85).coerceIn(0, 100)
    }

    fun setRoute(ctx: Context, r: Int) {
        NavHub.voiceRoute.value = r
        prefs(ctx).edit().putInt("route", r).apply()
    }

    fun setVolume(ctx: Context, v: Int) {
        NavHub.espVolume.value = v
        prefs(ctx).edit().putInt("vol", v).apply()
    }

    fun setVoice(ctx: Context, on: Boolean) {
        NavHub.voice.value = on
        prefs(ctx).edit().putBoolean("voice", on).apply()
    }
}
