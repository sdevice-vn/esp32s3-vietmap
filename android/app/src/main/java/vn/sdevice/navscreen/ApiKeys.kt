package vn.sdevice.navscreen

import android.content.Context

/** Lưu 2 key VietMap ngay trên điện thoại (SharedPreferences, riêng của app), không nằm trong mã nguồn/repo. */
object ApiKeys {
    private const val FILE = "vietmap_keys"
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** API key: dùng cho Route/Search/... (maps.vietmap.vn/api/...?apikey=) */
    fun apiKey(ctx: Context): String = prefs(ctx).getString("api_key", "") ?: ""

    /** Tile key: dùng cho bản đồ nền (style/tile). */
    fun tileKey(ctx: Context): String = prefs(ctx).getString("tile_key", "") ?: ""

    fun save(ctx: Context, apiKey: String, tileKey: String) {
        prefs(ctx).edit().putString("api_key", apiKey.trim()).putString("tile_key", tileKey.trim()).apply()
    }

    fun manualSpeedLimit(ctx: Context): Int = prefs(ctx).getInt("manual_speed_limit", 50).coerceIn(0, 160)

    fun saveManualSpeedLimit(ctx: Context, limit: Int) {
        prefs(ctx).edit().putInt("manual_speed_limit", limit.coerceIn(0, 160)).apply()
    }
}
