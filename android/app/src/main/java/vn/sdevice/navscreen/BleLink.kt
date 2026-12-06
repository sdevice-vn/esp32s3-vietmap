package vn.sdevice.navscreen

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** BLE central: quét theo tên "NavScreen", kết nối, xin MTU lớn, ghi từng dòng JSON (write no response), tự kết nối lại. */
@SuppressLint("MissingPermission")
class BleLink(private val ctx: Context, private val scope: CoroutineScope) {
    enum class Link { IDLE, SCANNING, CONNECTING, CONNECTED }

    companion object {
        val SERVICE: UUID = UUID.fromString("5c1a0001-6d8f-4b6e-9a3c-7f2d1e0b4a10")
        val CHAR: UUID = UUID.fromString("5c1a0002-6d8f-4b6e-9a3c-7f2d1e0b4a10")
        val AUDIO: UUID = UUID.fromString("5c1a0003-6d8f-4b6e-9a3c-7f2d1e0b4a10")
        const val DEVICE_NAME = "NavScreen"
    }

    val link = MutableStateFlow(Link.IDLE)
    /** Firmware có characteristic giọng nói (bản firmware cũ thì không). */
    val audioReady = MutableStateFlow(false)

    private val adapter: BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    private var gatt: BluetoothGatt? = null
    private var ch: BluetoothGattCharacteristic? = null
    private var audioCh: BluetoothGattCharacteristic? = null
    private val ioLock = Any()
    @Volatile private var mtu = 23
    @Volatile private var running = false
    private var scanning = false
    private val writeLock = Mutex()

    fun start() {
        running = true
        startScan()
    }

    fun stop() {
        running = false
        stopScan()
        gatt?.let { it.disconnect(); it.close() }
        gatt = null; ch = null; audioCh = null
        audioReady.value = false
        link.value = Link.IDLE
    }

    private fun retryLater(ms: Long = 2000) {
        if (!running) return
        scope.launch { delay(ms); if (running && link.value == Link.IDLE) startScan() }
    }

    private fun startScan() {
        val ad = adapter
        if (!running) return
        if (ad == null || !ad.isEnabled) { link.value = Link.IDLE; retryLater(3000); return }
        val scanner = ad.bluetoothLeScanner ?: run { retryLater(3000); return }
        val filters = listOf(ScanFilter.Builder().setDeviceName(DEVICE_NAME).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build()
        try {
            scanner.startScan(filters, settings, scanCb)
            scanning = true
            link.value = Link.SCANNING
        } catch (e: Exception) {
            link.value = Link.IDLE; retryLater(3000)
        }
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        try { adapter?.bluetoothLeScanner?.stopScan(scanCb) } catch (_: Exception) {}
    }

    private val scanCb = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!scanning) return
            stopScan()
            link.value = Link.CONNECTING
            gatt = result.device.connectGatt(ctx, false, gattCb, BluetoothDevice.TRANSPORT_LE)
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            link.value = Link.IDLE
            retryLater(3000)
        }
    }

    private val gattCb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (!g.requestMtu(185)) g.discoverServices()
            } else {
                g.close()
                if (gatt === g) { gatt = null; ch = null; audioCh = null }
                audioReady.value = false
                link.value = Link.IDLE
                retryLater()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) this@BleLink.mtu = mtu
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(SERVICE)
            val c = svc?.getCharacteristic(CHAR)
            if (status == BluetoothGatt.GATT_SUCCESS && c != null) {
                ch = c
                audioCh = svc.getCharacteristic(AUDIO)
                audioReady.value = audioCh != null
                link.value = Link.CONNECTED
            } else {
                g.disconnect()   // không đúng thiết bị / thiếu characteristic
            }
        }
    }

    /** Gửi một dòng (đã gồm '\n'), tự chia theo MTU. Gọi tuần tự; trả về false nếu chưa kết nối hoặc ghi lỗi. */
    suspend fun send(line: ByteArray): Boolean = writeLock.withLock {
        if (link.value != Link.CONNECTED) return@withLock false
        val chunk = (mtu - 3).coerceAtLeast(20)
        var off = 0
        while (off < line.size) {
            val end = minOf(off + chunk, line.size)
            val part = line.copyOfRange(off, end)
            var ok = false
            for (i in 0 until 20) {                  // stack BLE đầy bộ đệm thì thử lại sau 10 ms
                if (writeTo(ch, part)) { ok = true; break }
                delay(10)
            }
            if (!ok) return@withLock false
            off = end
            delay(6)
        }
        true
    }

    /** Số byte tối đa của một lần ghi (MTU - 3). */
    val payload: Int get() = (mtu - 3).coerceAtLeast(20)

    /** Ghi một gói âm thanh (không qua khoá của JSON để lời nói không làm đứng gói chỉ đường). false nếu chưa sẵn sàng hoặc ghi lỗi. */
    suspend fun sendAudio(data: ByteArray): Boolean {
        val c = audioCh ?: return false
        for (i in 0 until 30) {
            if (link.value != Link.CONNECTED) return false
            if (writeTo(c, data)) return true
            delay(8)
        }
        return false
    }

    private fun writeTo(c: BluetoothGattCharacteristic?, data: ByteArray): Boolean {
        val g = gatt ?: return false
        c ?: return false
        synchronized(ioLock) {
            return if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS
            } else {
                writeLegacy(g, c, data)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun writeLegacy(g: BluetoothGatt, c: BluetoothGattCharacteristic, data: ByteArray): Boolean {
        c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        c.value = data
        return g.writeCharacteristic(c)
    }
}
