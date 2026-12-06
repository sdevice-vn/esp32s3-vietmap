package vn.sdevice.navscreen

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.load(this)
        CameraStore.load(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Root() }
            }
        }
    }
}

private fun permissionList(): Array<String> = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val running by NavHub.running.collectAsState()
    val svc = remember { Intent(ctx, NavService::class.java) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val fine = res[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val ble = Build.VERSION.SDK_INT < 31 ||
            (res[Manifest.permission.BLUETOOTH_SCAN] == true && res[Manifest.permission.BLUETOOTH_CONNECT] == true)
        if (fine && ble) ContextCompat.startForegroundService(ctx, svc)
        else Toast.makeText(ctx, "Cần cấp quyền Vị trí và Thiết bị lân cận (Bluetooth)", Toast.LENGTH_LONG).show()
    }
    val ensureRunning = { if (!NavHub.running.value) launcher.launch(permissionList()) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Bản đồ") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Màn hình") })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MapScreen(ensureRunning)      // luôn giữ trong cây giao diện để bản đồ và điểm đã chọn không mất khi đổi tab
            if (tab == 1) Surface(Modifier.fillMaxSize()) {
                DeviceTab(running) { if (running) ctx.stopService(svc) else launcher.launch(permissionList()) }
            }
        }
    }
}

@Composable
private fun DeviceTab(running: Boolean, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    val link by NavHub.link.collectAsState()
    val simulating by NavHub.simulating.collectAsState()
    val limit by NavHub.manualLimit.collectAsState()
    val st by NavHub.state.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("NavScreen", fontSize = 26.sp, fontWeight = FontWeight.Bold)

        val linkText = when {
            !running -> "Đã dừng"
            link == BleLink.Link.CONNECTED -> "Đã kết nối màn hình"
            link == BleLink.Link.CONNECTING -> "Đang kết nối…"
            link == BleLink.Link.SCANNING -> "Đang tìm “NavScreen”…"
            else -> "Chưa kết nối (kiểm tra Bluetooth)"
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(linkText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    color = if (link == BleLink.Link.CONNECTED) Color(0xFF4ADE80) else Color.Unspecified)
                Text("Đang gửi", fontSize = 12.sp, color = Color.Gray)
                val over = st.l > 0 && st.v > st.l
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (st.v < 0) "--" else st.v.toString(), fontSize = 56.sp, fontWeight = FontWeight.Bold,
                        color = if (over) Color(0xFFF87171) else Color.Unspecified)
                    Text("km/h", fontSize = 18.sp, modifier = Modifier.padding(bottom = 10.dp))
                    Spacer(Modifier.weight(1f))
                    Text(if (st.l > 0) "Giới hạn ${st.l}" else "Giới hạn: --", fontSize = 18.sp)
                }
                val turn = TURN_NAMES.getOrNull(st.t)
                Text(if (turn == null) "Chưa có chỉ đường" else "$turn · ${st.d} m", fontSize = 18.sp)
                val next = TURN_NAMES.getOrNull(st.u)
                if (st.t == 0 && next != null && st.u != 0) Text("Sắp tới: $next", fontSize = 14.sp)
                if (st.s.isNotEmpty()) Text("→ ${st.s}", fontSize = 16.sp)
                if (st.r.isNotEmpty()) Text("Đang đi: ${st.r}", fontSize = 13.sp, color = Color.Gray)
                if (st.c > 0) Text(if (st.k == 2) "Camera bắn tốc độ: ${st.c} m" else "Camera phạt nguội: ${st.c} m", fontSize = 16.sp, color = Color(0xFFF59E0B))
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Giới hạn tốc độ (đặt tay)", fontSize = 16.sp)
                Text("Dùng khi bản đồ không cung cấp giới hạn", fontSize = 12.sp, color = Color.Gray)
            }
            OutlinedButton(onClick = { NavHub.manualLimit.value = (limit - 10).coerceAtLeast(0) }) { Text("−") }
            Text(if (limit == 0) "Tắt" else "$limit", fontSize = 18.sp, modifier = Modifier.padding(horizontal = 12.dp))
            OutlinedButton(onClick = { NavHub.manualLimit.value = (limit + 10).coerceAtMost(120) }) { Text("+") }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Chế độ mô phỏng", fontSize = 16.sp)
                Text("Chạy thử các kiểu rẽ, vượt tốc độ, camera (không cần GPS)", fontSize = 12.sp, color = Color.Gray)
            }
            Switch(checked = simulating, onCheckedChange = { NavHub.simulating.value = it })
        }

        val voice by NavHub.voice.collectAsState()
        val speechProblem by Speech.problem.collectAsState()
        val cams by NavHub.cameras.collectAsState()
        val scope0 = rememberCoroutineScope()
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Giọng nói", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("Đọc điểm rẽ, tên đường, quá tốc độ, camera", fontSize = 12.sp, color = Color.Gray)
                    }
                    Switch(checked = voice, onCheckedChange = { Settings.setVoice(ctx, it) })
                }
                if (speechProblem.isNotEmpty()) Text(speechProblem, fontSize = 12.sp, color = Color(0xFFF59E0B))
                val route by NavHub.voiceRoute.collectAsState()
                val espAudio by NavHub.espAudio.collectAsState()
                val link by NavHub.link.collectAsState()
                val vstat by NavHub.voiceStatus.collectAsState()
                val vol by NavHub.espVolume.collectAsState()
                Text("Phát giọng nói ra", fontSize = 13.sp, color = Color.Gray)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "Màn hình ESP32", 0 to "Điện thoại", 2 to "Cả hai").forEach { (id, label) ->
                        FilterChip(selected = route == id, onClick = { Settings.setRoute(ctx, id) }, label = { Text(label, fontSize = 12.sp, maxLines = 1) })
                    }
                }
                Text(
                    when {
                        route == 0 -> "Giọng nói phát trên điện thoại"
                        link != BleLink.Link.CONNECTED -> "Chưa kết nối màn hình, tạm phát trên điện thoại"
                        !espAudio -> "Firmware màn hình chưa hỗ trợ giọng nói (cần nạp bản mới), tạm phát trên điện thoại"
                        else -> "Màn hình đã sẵn sàng nhận giọng nói"
                    }, fontSize = 12.sp, color = if (route != 0 && link == BleLink.Link.CONNECTED && espAudio) Color(0xFF22C55E) else Color(0xFFF59E0B),
                )
                if (vstat.isNotEmpty()) Text(vstat, fontSize = 12.sp, color = Color(0xFFEF4444))
                if (route != 0) {
                    Text("Âm lượng loa màn hình: $vol%", fontSize = 13.sp, color = Color.Gray)
                    Slider(value = vol.toFloat(), onValueChange = { Settings.setVolume(ctx, it.toInt()) }, valueRange = 0f..100f)
                }
                OutlinedButton(onClick = {
                    Speech.init(ctx)
                    val msg = "Xin chào. Sau 200 mét, rẽ phải vào đường Nguyễn Trãi"
                    val toEsp = NavHub.voiceRoute.value != 0 && NavHub.espAudio.value
                    if (toEsp) NavHub.espVoice?.say(Say(msg, true))
                    if (NavHub.voiceRoute.value != 1 || !toEsp) Speech.speak(msg, true)
                }, modifier = Modifier.fillMaxWidth()) { Text("Thử giọng nói") }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Camera giám sát", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("VietMap chưa công khai API camera/giới hạn tốc độ, nên app dùng danh sách của bạn: ${cams.size} camera. " +
                    "Thêm bằng cách nhấn giữ trên bản đồ, hoặc dán văn bản mỗi dòng “vĩ độ, kinh độ, loại, giới hạn” (loại: phat hoặc toc) rồi bấm Nhập.", fontSize = 12.sp, color = Color.Gray)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val txt = ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                        val n = CameraStore.import(ctx, txt)
                        Toast.makeText(ctx, if (n > 0) "Đã nhập $n camera" else "Không có dòng hợp lệ trong clipboard", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.weight(1f)) { Text("Nhập từ clipboard") }
                    OutlinedButton(onClick = { CameraStore.clear(ctx) }, enabled = cams.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("Xoá hết") }
                }
                var rdiag by remember { mutableStateOf("") }
                var rbusy by remember { mutableStateOf(false) }
                OutlinedButton(
                    onClick = {
                        rbusy = true; rdiag = "Đang gọi Route…"
                        scope0.launch {
                            rdiag = try { VietMapApi.diagnoseRoute(ApiKeys.apiKey(ctx), NavHub.fix.value?.pt, NavHub.vehicle.value) } catch (e: Exception) { "Lỗi: ${e.message}" }
                            rbusy = false
                        }
                    },
                    enabled = !rbusy, modifier = Modifier.fillMaxWidth(),
                ) { Text("Dò dữ liệu chỉ dẫn VietMap (1 transaction)") }
                if (rdiag.isNotEmpty()) Text(rdiag, fontSize = 11.sp, color = Color.Gray)
            }
        }

        var apiKey by remember { mutableStateOf(ApiKeys.apiKey(ctx)) }
        var tileKey by remember { mutableStateOf(ApiKeys.tileKey(ctx)) }
        var showKeys by remember { mutableStateOf(false) }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Khoá VietMap", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Lấy ở maps.vietmap.vn. Khoá chỉ lưu trên điện thoại này.", fontSize = 12.sp, color = Color.Gray)
                val hide = if (showKeys) VisualTransformation.None else PasswordVisualTransformation()
                OutlinedTextField(
                    value = apiKey, onValueChange = { apiKey = it },
                    label = { Text("API key (Default key)") },
                    singleLine = true, visualTransformation = hide, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tileKey, onValueChange = { tileKey = it },
                    label = { Text("Tile key (Public Tile key)") },
                    singleLine = true, visualTransformation = hide, modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = showKeys, onCheckedChange = { showKeys = it })
                    Text("  Hiện khoá", fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        ApiKeys.save(ctx, apiKey, tileKey)
                        Toast.makeText(ctx, "Đã lưu khoá", Toast.LENGTH_SHORT).show()
                    }) { Text("Lưu") }
                }
                var diag by remember { mutableStateOf("") }
                var diagBusy by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                OutlinedButton(
                    onClick = {
                        diagBusy = true; diag = "Đang kiểm tra…"
                        scope.launch {
                            diag = try { VietMapApi.diagnoseMap(tileKey) } catch (e: Exception) { "Lỗi: ${e.message}" }
                            diagBusy = false
                        }
                    },
                    enabled = !diagBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Kiểm tra bản đồ (Tile key)") }
                if (diag.isNotEmpty()) Text(diag, fontSize = 12.sp, color = Color.Gray)
            }
        }

        Spacer(Modifier.height(8.dp))

        Button(
            onClick = onToggle,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(if (running) "Dừng" else "Bắt đầu", fontSize = 18.sp) }
    }
}
