package vn.sdevice.navscreen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Foreground service: giữ kết nối BLE + GPS khi tắt màn hình / chuyển sang app khác, mỗi giây gửi gói mới sang ESP32. */
class NavService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var ble: BleLink
    private lateinit var gps: GpsSource
    private lateinit var navigator: Navigator
    private lateinit var espVoice: EspVoice
    private val guide = Guide()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Gửi dữ liệu tới màn hình", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(
            this, 1, notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )

        NavHub.running.value = true
        Settings.load(this)
        CameraStore.load(this)
        Speech.init(this)
        ble = BleLink(this, scope)
        gps = GpsSource(this)
        navigator = Navigator(this, scope)
        espVoice = EspVoice(this, scope, ble)
        espVoice.start()
        NavHub.espVoice = espVoice
        ble.start()
        gps.start()
        navigator.start()

        scope.launch { ble.link.collect { NavHub.link.value = it } }
        scope.launch { ble.audioReady.collect { NavHub.espAudio.value = it } }
        scope.launch {                                   // đặt âm lượng loa màn hình khi kết nối và khi người dùng kéo thanh trượt
            NavHub.espVolume.combine(ble.link) { v, l -> if (l == BleLink.Link.CONNECTED) v else -1 }.collectLatest { v ->
                if (v >= 0) { delay(300); ble.send("{\"vol\":$v}\n".toByteArray()) }
            }
        }
        scope.launch { NavHub.simulating.collectLatest { on -> if (on) Simulator.run() } }
        scope.launch {                                   // giọng nói: lời nhắc rẽ, quá tốc độ, camera
            while (isActive) {
                val st = NavHub.navStatus.value
                val f = Frame(
                    active = NavHub.simulating.value || st is NavStatus.Active || st == NavStatus.Arrived,
                    offRoute = (st as? NavStatus.Active)?.offRoute == true,
                    arrived = st == NavStatus.Arrived,
                    turn = NavHub.turn,
                    v = NavHub.speedKmh,
                    limit = NavHub.snapshot().l,
                    camM = NavHub.cameraM,
                    camKind = NavHub.cameraKind,
                )
                val says = guide.update(f, SystemClock.elapsedRealtime())
                if (NavHub.voice.value) says.forEach { sy ->
                    val route = NavHub.voiceRoute.value
                    val toEsp = route != 0 && NavHub.espAudio.value
                    if (toEsp) espVoice.say(sy)
                    if (route != 1 || !toEsp) Speech.speak(sy.text, sy.urgent)   // điện thoại: khi chọn, chọn "cả hai", hoặc màn hình không nhận được giọng
                }
                delay(300)
            }
        }
        scope.launch {                                   // gửi khi có thay đổi, hoặc ít nhất mỗi giây (nhịp tim để màn hình không tự ẩn)
            var last: NavState? = null
            var lastSend = 0L
            while (isActive) {
                val s = NavHub.snapshot()
                NavHub.state.value = s
                val now = SystemClock.elapsedRealtime()
                if ((s != last && now - lastSend >= 250) || now - lastSend >= 1000) {
                    if (NavHub.link.value == BleLink.Link.CONNECTED) ble.send(s.toLine())
                    last = s
                    lastSend = now
                }
                delay(100)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onDestroy() {
        scope.cancel()
        ble.stop()
        gps.stop()
        NavHub.running.value = false
        NavHub.link.value = BleLink.Link.IDLE
        NavHub.simulating.value = false
        navigator.reset()
        Speech.shutdown()
        NavHub.espVoice = null
        NavHub.resetNav()
        super.onDestroy()
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("NavScreen")
            .setContentText("Đang gửi chỉ đường và tốc độ tới màn hình")
            .setOngoing(true)
            .build()

    private companion object { const val CH = "nav" }
}
