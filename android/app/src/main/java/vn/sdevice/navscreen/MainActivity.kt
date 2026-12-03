package vn.sdevice.navscreen

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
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

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF151F30)
private val Cyan = Color(0xFF35C6D0)
private val Muted = Color(0xFF9BA9BB)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NavHub.manualLimit.value = ApiKeys.manualSpeedLimit(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Cyan,
                    secondary = Color(0xFF82D7DB),
                    background = Navy,
                    surface = Panel,
                    onBackground = Color.White,
                    onSurface = Color.White,
                )
            ) { NavScreenHome() }
        }
    }
}

private fun requiredPermissions(): Array<String> = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= 31) {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavScreenHome() {
    val ctx = LocalContext.current
    val link by NavHub.link.collectAsState()
    val running by NavHub.running.collectAsState()
    val simulating by NavHub.simulating.collectAsState()
    val manualLimit by NavHub.manualLimit.collectAsState()
    val state by NavHub.state.collectAsState()
    var showSettings by remember { mutableStateOf(false) }
    var apiKey by remember { mutableStateOf(ApiKeys.apiKey(ctx)) }
    var tileKey by remember { mutableStateOf(ApiKeys.tileKey(ctx)) }
    var revealKeys by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf("connect") }

    val serviceIntent = remember(ctx) { Intent(ctx, NavService::class.java) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val nearby = Build.VERSION.SDK_INT < 31 || (
            (result[Manifest.permission.BLUETOOTH_SCAN] == true || ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) &&
            (result[Manifest.permission.BLUETOOTH_CONNECT] == true || ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
        )
        if (fine && nearby) {
            if (pendingAction == "navigate" && (ApiKeys.apiKey(ctx).isBlank() || ApiKeys.tileKey(ctx).isBlank())) {
                showSettings = true
                Toast.makeText(ctx, "Nhập Services API key và Tile key trước khi mở bản đồ.", Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }
            ContextCompat.startForegroundService(ctx, serviceIntent)
            if (pendingAction == "navigate") ctx.startActivity(Intent(ctx, NavigationActivity::class.java))
        } else {
            Toast.makeText(ctx, "NavScreen cần quyền vị trí và Bluetooth để hoạt động.", Toast.LENGTH_LONG).show()
        }
    }

    fun ensureConnected(action: String) {
        pendingAction = action
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        if (missing.isEmpty()) {
            if (action == "navigate" && (ApiKeys.apiKey(ctx).isBlank() || ApiKeys.tileKey(ctx).isBlank())) {
                showSettings = true
                Toast.makeText(ctx, "Nhập Services API key và Tile key trước khi mở bản đồ.", Toast.LENGTH_LONG).show()
                return
            }
            ContextCompat.startForegroundService(ctx, serviceIntent)
            if (action == "navigate") ctx.startActivity(Intent(ctx, NavigationActivity::class.java))
        } else permissionLauncher.launch(missing)
    }

    Scaffold(
        containerColor = Navy,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("NavScreen", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        Text("Trợ lý dẫn đường cho màn hình ESP32", color = Muted, fontSize = 11.sp)
                    }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Cài đặt", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy)
            )
        }
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // BLE state
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).background(if (link == BleLink.Link.CONNECTED) Color(0xFF123D3C) else Color(0xFF303A49), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(
                            if (link == BleLink.Link.CONNECTED) Icons.Default.BluetoothConnected else Icons.Default.BluetoothDisabled,
                            contentDescription = null,
                            tint = if (link == BleLink.Link.CONNECTED) Cyan else Muted,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("MÀN HÌNH NAVSCREEN", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(
                            when {
                                link == BleLink.Link.CONNECTED -> "Đã kết nối"
                                link == BleLink.Link.CONNECTING -> "Đang kết nối…"
                                link == BleLink.Link.SCANNING -> "Đang tìm thiết bị…"
                                running -> "Đang chờ màn hình NavScreen"
                                else -> "Chưa kết nối"
                            }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (running) TextButton(onClick = { ctx.stopService(serviceIntent) }) { Text("Ngắt") }
                    else Button(onClick = { ensureConnected("connect") }) { Text("Kết nối") }
                }
            }

            // Speed preview
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Speed, contentDescription = null, tint = Cyan)
                        Spacer(Modifier.width(8.dp))
                        Text("TRẠNG THÁI GỬI SANG ESP32", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Spacer(Modifier.weight(1f))
                        if (simulating) AssistChip(onClick = {}, label = { Text("MÔ PHỎNG") })
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(if (state.v < 0) "--" else state.v.toString(), fontSize = 64.sp, fontWeight = FontWeight.Bold, color = if (state.l > 0 && state.v > state.l) Color(0xFFFF6B6B) else Color.White)
                        Text("km/h", Modifier.padding(start = 8.dp, bottom = 12.dp), color = Muted, fontSize = 17.sp)
                        Spacer(Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("GIỚI HẠN", color = Muted, fontSize = 10.sp)
                            Text(if (state.l > 0) "${state.l} km/h" else "Chưa đặt", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }
                    HorizontalDivider(color = Color(0xFF2B394C))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(TURN_NAMES.getOrNull(state.t) ?: "Chưa có lộ trình", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (state.t >= 0) Text("${state.d} m", color = Cyan, fontWeight = FontWeight.Bold)
                    }
                    if (state.s.isNotBlank()) Text(state.s, color = Muted, fontSize = 13.sp, maxLines = 1)
                    if (state.c > 0) Text("Cảnh báo camera: ${state.c} m", color = Color(0xFFFFC46B), fontWeight = FontWeight.SemiBold)
                }
            }

            // Main CTA
            Button(
                onClick = { ensureConnected("navigate") },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Navy)
            ) {
                Icon(Icons.Default.Map, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text("MỞ BẢN ĐỒ & DẪN ĐƯỜNG", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }

            // speed limit
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Giới hạn tốc độ thủ công", fontWeight = FontWeight.SemiBold)
                    Text("Dùng làm dự phòng khi tuyến đường không có dữ liệu giới hạn tốc độ.", color = Muted, fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = {
                            val next = (manualLimit - 5).coerceAtLeast(0)
                            NavHub.manualLimit.value = next
                            ApiKeys.saveManualSpeedLimit(ctx, next)
                        }) { Text("−5") }
                        Spacer(Modifier.weight(1f))
                        Text(if (manualLimit == 0) "TẮT" else "$manualLimit km/h", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = {
                            val next = (manualLimit + 5).coerceAtMost(160)
                            NavHub.manualLimit.value = next
                            ApiKeys.saveManualSpeedLimit(ctx, next)
                        }) { Text("+5") }
                    }
                }
            }

            // simulator
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Chế độ thử nghiệm", fontWeight = FontWeight.SemiBold)
                        Text("Thử hướng rẽ, quá tốc độ và cảnh báo giả lập khi chưa chạy VietMap.", color = Muted, fontSize = 12.sp)
                    }
                    Switch(checked = simulating, onCheckedChange = {
                        if (!running && it) ensureConnected("connect")
                        NavHub.simulating.value = it
                    })
                }
            }

            Text("Mẹo: hãy kết nối màn hình trước khi bắt đầu chạy thử. Giữ ứng dụng chạy nền để BLE tiếp tục gửi dữ liệu.", color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Cài đặt VietMap") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Services API key dùng cho tìm kiếm/định tuyến. Tile key dùng để tải bản đồ. Hai loại key không thay thế cho nhau.", color = Muted, fontSize = 12.sp)
                    val transformation = if (revealKeys) VisualTransformation.None else PasswordVisualTransformation()
                    OutlinedTextField(apiKey, { apiKey = it }, label = { Text("Services API key") }, singleLine = true, visualTransformation = transformation)
                    OutlinedTextField(tileKey, { tileKey = it }, label = { Text("Tile key") }, singleLine = true, visualTransformation = transformation)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = revealKeys, onCheckedChange = { revealKeys = it })
                        Text("Hiện key", fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    ApiKeys.save(ctx, apiKey, tileKey)
                    showSettings = false
                    Toast.makeText(ctx, "Đã lưu cài đặt trên điện thoại", Toast.LENGTH_SHORT).show()
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Đóng") } },
            containerColor = Panel
        )
    }
}
