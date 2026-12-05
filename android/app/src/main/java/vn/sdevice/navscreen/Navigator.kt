package vn.sdevice.navscreen

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bộ dẫn đường chạy trong NavService (nên vẫn chạy khi tắt màn hình):
 *  - điểm đến/phương tiện đổi (hoặc routeEpoch tăng) -> gọi Route v4;
 *  - mỗi vị trí GPS -> bám lên tuyến, cập nhật NavHub.turn (khoảng cách + kiểu rẽ) để NavService gửi sang ESP32;
 *  - lệch tuyến > 40 m trong 3 lần liên tiếp -> tính lại (tối đa 1 lần / 8 giây, tiết kiệm transaction).
 */
class Navigator(private val ctx: Context, private val scope: CoroutineScope) {
    private var hintSeg = 0
    private var offCount = 0
    private var lastRouteAt = 0L

    fun start() {
        scope.launch {
            combine(NavHub.destination, NavHub.vehicle, NavHub.routeEpoch) { d, v, _ -> d to v }
                .collectLatest { (dest, vehicle) -> if (dest == null) clear() else compute(dest, vehicle) }
        }
        scope.launch { NavHub.fix.filterNotNull().collect { onFix(it) } }
        scope.launch { NavHub.driveSim.collectLatest { on ->
                if (on) driveAlongRoute() else { NavHub.speedKmh = -1 }
            } }
    }

    /** Dọn sạch khi service dừng. */
    fun reset() {
        NavHub.destination.value = null
        NavHub.driveSim.value = false
        NavHub.fix.value = null
        clear()
    }

    private fun clear() {
        NavHub.deskOrigin.value = null
        NavHub.route.value = null
        NavHub.navStatus.value = NavStatus.Idle
        NavHub.clearRoute()
        NavHub.driveSim.value = false
    }

    private suspend fun compute(dest: Place, vehicle: String) {
        NavHub.navStatus.value = NavStatus.Routing
        val from = withTimeoutOrNull(20_000) {
            combine(NavHub.fix, NavHub.deskOrigin) { f, o -> f?.pt ?: o }.filterNotNull().first()
        }
        if (from == null) {
            NavHub.navStatus.value = NavStatus.Error("Chưa có vị trí GPS. Ra chỗ thoáng, hoặc dùng “Thử trên bàn” để chạy thử")
            return
        }
        val r = try {
            VietMapApi.route(ApiKeys.apiKey(ctx), from, dest.pt, vehicle)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            NavHub.navStatus.value = NavStatus.Error(e.message ?: "Không tính được đường")
            return
        }
        hintSeg = 0
        offCount = 0
        lastRouteAt = SystemClock.elapsedRealtime()
        NavHub.route.value = r
        publish(r, 0.0, offRoute = false)
    }

    private fun onFix(f: Fix) {
        val r = NavHub.route.value ?: return
        val dest = NavHub.destination.value ?: return
        when (NavHub.navStatus.value) {
            is NavStatus.Routing, is NavStatus.Error, NavStatus.Idle -> return
            else -> {}
        }
        val sn = r.snap(f.pt, hintSeg) ?: return
        if (sn.offM > Route.ON_ROUTE_M) {
            offCount++
            NavHub.navStatus.value = remaining(r, sn.along, offRoute = true)
            val now = SystemClock.elapsedRealtime()
            if (offCount >= 3 && now - lastRouteAt >= 8_000) {
                lastRouteAt = now
                NavHub.routeEpoch.value++
            }
            return
        }
        offCount = 0
        hintSeg = sn.seg
        if (r.lengthM - sn.along < ARRIVE_M) {
            NavHub.turn = TurnInfo(7, 0, dest.name, 0, 7, "", -2)
            NavHub.cameraM = 0; NavHub.cameraKind = 0
            NavHub.remainM = 0; NavHub.remainSec = 0
            NavHub.navStatus.value = NavStatus.Arrived
        } else publish(r, sn.along, offRoute = false)
    }

    private var rc: RouteCams? = null

    private fun camsFor(r: Route): RouteCams {
        val c = NavHub.cameras.value
        val cur = rc
        if (cur != null && cur.route === r && cur.src === c) return cur
        return RouteCams(r, c).also { rc = it }
    }

    private fun publish(r: Route, along: Double, offRoute: Boolean) {
        NavHub.turn = r.upcoming(along)
        val st = remaining(r, along, offRoute)
        NavHub.navStatus.value = st
        NavHub.remainM = st.remainingM
        NavHub.remainSec = st.remainingSec

        // Camera phía trước trên tuyến (nếu có trong danh sách của người dùng); camera tốc độ có giới hạn thì áp giới hạn đó khi tới gần
        val nc = camsFor(r).next(along)
        val dc = if (nc != null) nc.first - along else Double.MAX_VALUE
        if (nc != null && dc <= CAM_RANGE_M) { NavHub.cameraM = dc.toInt().coerceAtLeast(1); NavHub.cameraKind = nc.second.kind }
        else { NavHub.cameraM = 0; NavHub.cameraKind = 0 }
        val routeLimit = r.limitAt(along)
        NavHub.sdkLimit = when {
            routeLimit > 0 -> routeLimit
            nc != null && dc <= 300 && nc.second.limit > 0 -> nc.second.limit
            else -> 0
        }
    }

    private fun remaining(r: Route, along: Double, offRoute: Boolean): NavStatus.Active {
        val rem = (r.lengthM - along).coerceAtLeast(0.0)
        val sec = if (r.lengthM > 0) (r.timeMs / 1000.0 * rem / r.lengthM).toInt() else 0
        return NavStatus.Active(rem.toInt(), sec, offRoute)
    }

    /** Chạy thử: xe ảo chạy dọc tuyến ~50 km/h, mỗi giây phát một vị trí giả (GpsSource tạm bỏ qua GPS thật). */
    private suspend fun driveAlongRoute() {
        var cur: Route? = null
        var along = 0.0
        try {
            while (scope.isActive) {
                val r = NavHub.route.value
                if (r == null) { delay(500); continue }
                if (r !== cur) { cur = r; along = 0.0 }          // tuyến mới (tính lại) -> xuất phát từ đầu tuyến mới
                NavHub.speedKmh = SIM_KMH
                NavHub.fix.value = Fix(r.pointAt(along), r.headingAt(along).toFloat(), SIM_KMH)
                if (along >= r.lengthM) break
                along = minOf(r.lengthM, along + SIM_KMH / 3.6)
                delay(1000)
            }
        } finally {
            NavHub.speedKmh = -1
        }
    }

    private companion object {
        const val ARRIVE_M = 20.0
        const val CAM_RANGE_M = 1000.0
        const val SIM_KMH = 50
    }
}
