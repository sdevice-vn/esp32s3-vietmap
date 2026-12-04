package vn.sdevice.navscreen

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlin.math.roundToInt

/** Vị trí + tốc độ hiện tại lấy từ GPS của điện thoại (m/s -> km/h). Bỏ qua khi đang mô phỏng. */
@SuppressLint("MissingPermission")
class GpsSource(ctx: Context) : LocationListener {
    private val lm = ctx.getSystemService(LocationManager::class.java)

    fun start() {
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        } catch (_: Exception) { }
    }

    fun stop() {
        try { lm.removeUpdates(this) } catch (_: Exception) { }
    }

    override fun onLocationChanged(l: Location) {
        if (NavHub.simulating.value || NavHub.driveSim.value) return
        val spd = if (l.hasSpeed()) (l.speed * 3.6f).roundToInt() else -1
        NavHub.speedKmh = spd
        if (!l.hasAccuracy() || l.accuracy <= 60f) {      // bỏ vị trí quá kém (đang dò GPS) để khỏi báo lạc đường oan
            NavHub.fix.value = Fix(Pt(l.latitude, l.longitude), if (l.hasBearing()) l.bearing else -1f, spd)
        }
    }

    override fun onProviderDisabled(provider: String) { if (!NavHub.simulating.value) NavHub.speedKmh = -1 }
    override fun onProviderEnabled(provider: String) {}
    @Deprecated("Cần cho Android < 11")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
}
