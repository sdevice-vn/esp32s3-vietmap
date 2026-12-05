package vn.sdevice.navscreen

import android.content.Context

/** Lưu danh sách camera trên điện thoại (SharedPreferences) và đồng bộ vào NavHub.cameras. */
object CameraStore {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("nav_cameras", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        NavHub.cameras.value = CamCodec.parse(prefs(ctx).getString("list", "") ?: "")
    }

    private fun save(ctx: Context, list: List<Cam>) {
        prefs(ctx).edit().putString("list", CamCodec.serialize(list)).apply()
        NavHub.cameras.value = list
    }

    fun add(ctx: Context, cam: Cam) = save(ctx, NavHub.cameras.value + cam)

    /** Nhập từ văn bản (CSV), trả về số camera đọc được. */
    fun import(ctx: Context, text: String): Int {
        val add = CamCodec.parse(text)
        if (add.isNotEmpty()) save(ctx, NavHub.cameras.value + add)
        return add.size
    }

    fun clear(ctx: Context) = save(ctx, emptyList())
}
