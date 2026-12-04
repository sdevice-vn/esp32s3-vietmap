package vn.sdevice.navscreen

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import kotlin.math.roundToInt

/** Vị trí + tốc độ hiện tại lấy từ GPS của điện thoại (m/s -> km/h). Bỏ qua khi đang mô phỏng. */
@SuppressLint("MissingPermission")
class GpsSource(ctx: Context) : LocationListener {
    private val lm = ctx.getSystemService(LocationManager::class.java)

    private var lastGpsAt = -60_000L

    fun start() {
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        } catch (_: Exception) { }
        try {      // vị trí mạng: chỉ dùng để có điểm xuất phát khi chưa dẫn đường và chưa bắt được GPS (trong nhà)
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, this, Looper.getMainLooper())
        } catch (_: Exception) { }
    }

    fun stop() {
        try { lm.removeUpdates(this) } catch (_: Exception) { }
    }

    override fun onLocationChanged(l: Location) {
        if (NavHub.simulating.value || NavHub.driveSim.value) return
        val isGps = l.provider == LocationManager.GPS_PROVIDER
        val now = SystemClock.elapsedRealtime()
        if (isGps) lastGpsAt = now
        else if (NavHub.route.value != null || now - lastGpsAt < 15_000) return    // đang dẫn đường hoặc GPS còn tốt: bỏ vị trí mạng (kém chính xác)
        val spd = if (!isGps) -1 else if (l.hasSpeed()) (l.speed * 3.6f).roundToInt() else -1
        if (isGps) NavHub.speedKmh = spd
        if (!l.hasAccuracy() || l.accuracy <= (if (isGps) 60f else 300f)) {      // bỏ vị trí quá kém (đang dò GPS) để khỏi báo lạc đường oan
            NavHub.fix.value = Fix(Pt(l.latitude, l.longitude), if (l.hasBearing()) l.bearing else -1f, spd)
        }
    }

    override fun onProviderDisabled(provider: String) { if (!NavHub.simulating.value) NavHub.speedKmh = -1 }
    override fun onProviderEnabled(provider: String) {}
    @Deprecated("Cần cho Android < 11")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
