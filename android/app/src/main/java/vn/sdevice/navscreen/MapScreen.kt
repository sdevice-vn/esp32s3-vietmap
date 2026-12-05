package vn.sdevice.navscreen

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.os.Handler
import android.os.Looper
import vn.vietmap.vietmapsdk.Vietmap
import vn.vietmap.vietmapsdk.log.Logger
import vn.vietmap.vietmapsdk.log.LoggerDefinition
import vn.vietmap.vietmapsdk.camera.CameraPosition
import vn.vietmap.vietmapsdk.camera.CameraUpdateFactory
import vn.vietmap.vietmapsdk.geometry.LatLng
import vn.vietmap.vietmapsdk.geometry.LatLngBounds
import vn.vietmap.vietmapsdk.maps.VietMapGL
import vn.vietmap.vietmapsdk.maps.MapView
import vn.vietmap.vietmapsdk.maps.Style
import vn.vietmap.vietmapsdk.style.layers.CircleLayer
import vn.vietmap.vietmapsdk.style.layers.LineLayer
import vn.vietmap.vietmapsdk.style.layers.Property
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory
import vn.vietmap.vietmapsdk.style.sources.GeoJsonSource
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point

private const val SRC_ROUTE = "nav-route-src"
private const val SRC_DEST = "nav-dest-src"
private const val SRC_ME = "nav-me-src"
private const val SRC_CAM = "nav-cam-src"

/** Bản đồ nền theo Tile key: style "Street" của VietMap (tài liệu: maps.vietmap.vn/docs/map-api/tilemap). */
private fun styleUrl(tileKey: String, id: String) = when {
    tileKey.isBlank() -> ""
    id.startsWith("api-") -> "https://maps.vietmap.vn/api/maps/${id.removePrefix("api-")}/styles.json?apikey=$tileKey"   // style kiểu cũ
    else -> "https://maps.vietmap.vn/maps/styles/$id/style.json?apikey=$tileKey"
}

/** Các kiểu nền của VietMap (tài liệu Tilemap): tm = Đường, lm = Sáng, dm = Tối, hm = Vệ tinh + nhãn. */
private val STYLES = listOf("tm" to "Đường", "lm" to "Sáng", "dm" to "Tối", "hm" to "Vệ tinh")

private fun fmtDist(m: Int) = if (m < 1000) "$m m" else String.format("%.1f km", m / 1000.0)
private fun fmtTime(sec: Int) = if (sec < 3600) "${(sec + 59) / 60} phút" else "${sec / 3600} giờ ${(sec % 3600 + 59) / 60} phút"

/** Tab "Bản đồ": tìm địa chỉ (Autocomplete) -> chọn điểm đến -> tính đường -> dẫn đường và gửi sang màn hình ESP32. */
@Composable
fun MapScreen(ensureRunning: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val fix by NavHub.fix.collectAsState()
    val route by NavHub.route.collectAsState()
    val cams by NavHub.cameras.collectAsState()
    val destination by NavHub.destination.collectAsState()
    val status by NavHub.navStatus.collectAsState()
    val vehicle by NavHub.vehicle.collectAsState()
    val driveSim by NavHub.driveSim.collectAsState()
    val turnPreview by NavHub.state.collectAsState()

    var mapRef by remember { mutableStateOf<VietMapGL?>(null) }
    var styleId by rememberSaveable { mutableStateOf("tm") }
    var mapInfo by remember { mutableStateOf("") }
    var mapLog by remember { mutableStateOf("") }
    var showDiag by rememberSaveable { mutableStateOf(false) }
    var camDialog by remember { mutableStateOf(false) }
    var camLimit by remember { mutableStateOf("60") }
    var pending by remember { mutableStateOf<Place?>(null) }          // điểm đã chọn, chưa bấm "Chỉ đường"
    var query by remember { mutableStateOf("") }
    var suppressSearch by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<Suggestion>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }

    val tileKey = remember { ApiKeys.tileKey(ctx) }
    val apiKey = remember { ApiKeys.apiKey(ctx) }

    // Tìm sau khi người dùng ngừng gõ 0,6 giây, tối thiểu 3 ký tự: mỗi lần gọi Autocomplete tính 1 transaction.
    LaunchedEffect(query) {
        if (suppressSearch) { suppressSearch = false; return@LaunchedEffect }
        searchError = null
        if (query.trim().length < 3) { suggestions = emptyList(); return@LaunchedEffect }
        delay(600)
        searching = true
        try {
            val focus = NavHub.fix.value?.pt ?: mapRef?.cameraPosition?.target?.let { Pt(it.latitude, it.longitude) }
            suggestions = VietMapApi.autocomplete(ApiKeys.apiKey(ctx), query.trim(), focus)
            if (suggestions.isEmpty()) searchError = "Không tìm thấy địa chỉ"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            suggestions = emptyList(); searchError = e.message ?: "Lỗi tìm kiếm"
        } finally { searching = false }
    }

    fun choose(p: Place) {
        pending = p
        suggestions = emptyList()
        mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.pt.lat, p.pt.lng), 16.0), 600)
    }

    val pendForCam = pending
    if (camDialog && pendForCam != null) AlertDialog(
        onDismissRequest = { camDialog = false },
        title = { Text("Camera bắn tốc độ") },
        text = {
            OutlinedTextField(value = camLimit, onValueChange = { camLimit = it.filter(Char::isDigit).take(3) },
                label = { Text("Giới hạn tốc độ tại camera (km/h)") }, singleLine = true)
        },
        confirmButton = {
            TextButton(onClick = {
                CameraStore.add(ctx, Cam(pendForCam.pt, 2, camLimit.toIntOrNull()?.takeIf { it in 5..140 } ?: 0))
                camDialog = false; pending = null
                Toast.makeText(ctx, "Đã thêm camera tốc độ", Toast.LENGTH_SHORT).show()
            }) { Text("Thêm") }
        },
        dismissButton = { TextButton(onClick = { camDialog = false }) { Text("Huỷ") } },
    )

    Box(Modifier.fillMaxSize()) {
        if (tileKey.isBlank()) {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("Chưa có khoá VietMap", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text("Mở tab “Màn hình”, nhập API key và Tile key trong thẻ “Khoá VietMap”, bấm Lưu rồi mở lại app.", fontSize = 14.sp)
            }
        } else {
            VietMapView(
                styleUrl = styleUrl(tileKey, styleId),
                onInfo = { mapInfo = it },
                onLog = { mapLog = it },
                route = route,
                cams = cams,
                dest = destination?.pt ?: pending?.pt,
                fix = fix,
                follow = status is NavStatus.Active,
                onMap = { mapRef = it },
                onLongPress = { pt ->
                    if (destination == null) choose(Place("Điểm đã chọn", "%.5f, %.5f".format(pt.lat, pt.lng), pt))
                },
            )
        }

        // ---- Ô tìm kiếm + gợi ý ----
        if (tileKey.isNotBlank() && destination == null) Column(Modifier.fillMaxWidth().padding(12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Tìm địa chỉ, địa điểm…") },
                trailingIcon = {
                    when {
                        searching -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        query.isNotEmpty() -> TextButton(onClick = { query = ""; suggestions = emptyList(); pending = null }) { Text("Xoá") }
                        else -> {}
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                ),
            )
            if (suggestions.isNotEmpty()) Card(Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(max = 280.dp)) {
                LazyColumn {
                    items(suggestions, key = { it.refId }) { s ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                suppressSearch = true
                                query = s.display
                                scope.launch {
                                    try { choose(VietMapApi.place(ApiKeys.apiKey(ctx), s.refId)) }
                                    catch (e: Exception) { Toast.makeText(ctx, e.message ?: "Lỗi lấy địa điểm", Toast.LENGTH_LONG).show() }
                                }
                            }.padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(s.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (s.display != s.name) Text(s.display, fontSize = 12.sp, color = Color.Gray, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider()
                    }
                }
            }
            searchError?.let {
                Card(Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(it, Modifier.padding(12.dp), fontSize = 13.sp, color = Color(0xFFF59E0B)) }
            }
        }

        // ---- Thẻ điều khiển phía dưới ----
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        if (tileKey.isNotBlank()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                STYLES.forEach { (id, label) ->
                    FilterChip(selected = styleId == id, onClick = { styleId = id }, label = { Text(label, fontSize = 12.sp, maxLines = 1) })
                }
                TextButton(onClick = { showDiag = !showDiag }) { Text(if (showDiag) "Ẩn chẩn đoán" else "Chẩn đoán", fontSize = 11.sp, maxLines = 1) }
            }
            if (showDiag && (mapInfo.isNotEmpty() || mapLog.isNotEmpty())) Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Column(Modifier.padding(8.dp)) {
                    if (mapInfo.isNotEmpty()) Text(mapInfo, fontSize = 10.sp, lineHeight = 12.sp, color = Color.LightGray)
                    if (mapLog.isNotEmpty()) Text(mapLog, fontSize = 9.sp, lineHeight = 11.sp, color = Color(0xFFFF8A80))
                }
            }
        }
        Card(Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val dest = destination
                val pend = pending
                when {
                    dest == null && pend == null -> {
                        Text("Gõ địa chỉ ở trên, hoặc nhấn giữ trên bản đồ để chọn điểm đến.", fontSize = 14.sp)
                        if (apiKey.isBlank()) Text("Chưa nhập API key: tìm địa chỉ và chỉ đường sẽ không chạy.", fontSize = 12.sp, color = Color(0xFFF59E0B))
                    }
                    dest == null && pend != null -> {
                        Text(pend.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(pend.address, fontSize = 12.sp, color = Color.Gray, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("%.5f, %.5f".format(pend.pt.lat, pend.pt.lng), fontSize = 11.sp, color = Color.Gray)
                        VehicleChips(vehicle)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                CameraStore.add(ctx, Cam(pend.pt, 1)); pending = null
                                Toast.makeText(ctx, "Đã thêm camera phạt nguội", Toast.LENGTH_SHORT).show()
                            }) { Text("+ Camera phạt nguội", fontSize = 12.sp) }
                            OutlinedButton(onClick = { camDialog = true }) { Text("+ Camera tốc độ", fontSize = 12.sp) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { pending = null }) { Text("Bỏ") }
                            Button(onClick = {
                                if (apiKey.isBlank()) Toast.makeText(ctx, "Cần nhập API key trước", Toast.LENGTH_LONG).show()
                                else { ensureRunning(); NavHub.destination.value = pend; query = "" }
                            }, modifier = Modifier.weight(1f)) { Text("Chỉ đường") }
                        }
                    }
                    dest != null -> {
                        Text(dest.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("%.5f, %.5f".format(dest.pt.lat, dest.pt.lng), fontSize = 11.sp, color = Color.Gray)
                        when (val s = status) {
                            NavStatus.Idle, NavStatus.Routing -> Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("  Đang tính đường…", fontSize = 14.sp)
                            }
                            is NavStatus.Active -> {
                                Text("Còn ${fmtDist(s.remainingM)} · ${fmtTime(s.remainingSec)}", fontSize = 15.sp)
                                val turn = TURN_NAMES.getOrNull(turnPreview.t)
                                if (turn != null) Text("Màn hình: $turn · ${turnPreview.d} m ${turnPreview.s}".trim(), fontSize = 13.sp, color = Color.Gray)
                                if (s.offRoute) Text("Đang lệch tuyến, sẽ tính lại…", fontSize = 13.sp, color = Color(0xFFF59E0B))
                            }
                            NavStatus.Arrived -> Text("Đã đến nơi", fontSize = 16.sp, color = Color(0xFF4ADE80))
                            is NavStatus.Error -> Text(s.msg, fontSize = 13.sp, color = Color(0xFFF87171))
                        }
                        if (status is NavStatus.Active || status == NavStatus.Arrived) VehicleChips(vehicle)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = driveSim, onCheckedChange = { NavHub.driveSim.value = it }, enabled = route != null)
                            Text("  Chạy thử theo tuyến", fontSize = 13.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                NavHub.destination.value = null; pending = null; query = ""
                            }, modifier = Modifier.weight(1f)) { Text("Dừng") }
                            if (status is NavStatus.Error) {
                                if (fix == null) OutlinedButton(onClick = {
                                    NavHub.deskOrigin.value = Pt(dest.pt.lat + 0.012, dest.pt.lng + 0.012)   // gần đích ~1,3 km; Route API tự bám vào đường gần nhất
                                    NavHub.routeEpoch.value++
                                }, modifier = Modifier.weight(1f)) { Text("Thử trên bàn") }
                                Button(onClick = { NavHub.routeEpoch.value++ }, modifier = Modifier.weight(1f)) { Text("Thử lại") }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun VehicleChips(vehicle: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = vehicle == "motorcycle", onClick = { NavHub.vehicle.value = "motorcycle" }, label = { Text("Xe máy") })
        FilterChip(selected = vehicle == "car", onClick = { NavHub.vehicle.value = "car" }, label = { Text("Ô tô") })
    }
}

/** MapView của SDK VietMap trong Compose: vẽ tuyến, điểm đến, vị trí xe; chế độ dẫn đường thì camera bám theo xe. */
@Composable
private fun VietMapView(
    styleUrl: String,
    route: Route?,
    cams: List<Cam>,
    dest: Pt?,
    fix: Fix?,
    follow: Boolean,
    onMap: (VietMapGL) -> Unit,
    onLongPress: (Pt) -> Unit,
    onInfo: (String) -> Unit,
    onLog: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val mapView = remember { Vietmap.getInstance(ctx); MapView(ctx) }
    var map by remember { mutableStateOf<VietMapGL?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    val longPress by rememberUpdatedState(onLongPress)
    val logSink by rememberUpdatedState(onLog)
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val lines = ArrayDeque<String>()
        val pins = ArrayList<String>()   // dòng của TileFix: giữ lại 4 dòng đầu, không bị đẩy ra
        fun add(level: String, tag: String, msg: String) {
            val pin = tag == "TileFix"
            val line = "$level/$tag: ${msg.replace('\n', ' ').take(if (pin) 230 else 120)}"
            synchronized(lines) {
                if (pin) { if (pins.size < 4) pins.add(line) }
                else {
                    if (lines.lastOrNull() == line) return
                    lines.addLast(line); while (lines.size > 4) lines.removeFirst()
                }
                val text = (pins + lines).joinToString("\n")
                main.post { logSink(text) }
            }
        }
        Logger.setLoggerDefinition(object : LoggerDefinition {
            override fun v(tag: String, msg: String) {}
            override fun v(tag: String, msg: String, tr: Throwable?) {}
            override fun d(tag: String, msg: String) {}
            override fun d(tag: String, msg: String, tr: Throwable?) {}
            override fun i(tag: String, msg: String) {}
            override fun i(tag: String, msg: String, tr: Throwable?) {}
            override fun w(tag: String, msg: String) { add("W", tag, msg) }
            override fun w(tag: String, msg: String, tr: Throwable?) { add("W", tag, msg) }
            override fun e(tag: String, msg: String) { add("E", tag, msg) }
            override fun e(tag: String, msg: String, tr: Throwable?) { add("E", tag, msg) }
        })
        onDispose { }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_CREATE -> mapView.onCreate(null)
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {   // composable bị gỡ khi activity vẫn sống
                mapView.onPause(); mapView.onStop(); mapView.onDestroy()
            }
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.isRotateGesturesEnabled = true
            m.cameraPosition = CameraPosition.Builder().target(LatLng(16.0, 106.5)).zoom(4.8).build()   // toàn Việt Nam
            mapView.addOnDidFailLoadingMapListener { msg -> onInfo("Lỗi nạp bản đồ: ${msg.take(160)}") }
            m.addOnMapLongClickListener { ll -> longPress(Pt(ll.latitude, ll.longitude)); true }
            map = m
            onMap(m)
        }
    }

    LaunchedEffect(map, styleUrl) {
        val m = map ?: return@LaunchedEffect
        styleReady = false
        m.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
            style.addSource(GeoJsonSource(SRC_ROUTE, FeatureCollection.fromFeatures(emptyList<Feature>())))
            style.addSource(GeoJsonSource(SRC_DEST, FeatureCollection.fromFeatures(emptyList<Feature>())))
            style.addSource(GeoJsonSource(SRC_ME, FeatureCollection.fromFeatures(emptyList<Feature>())))
            style.addSource(GeoJsonSource(SRC_CAM, FeatureCollection.fromFeatures(emptyList<Feature>())))
            style.addLayer(LineLayer("nav-route-casing", SRC_ROUTE).withProperties(
                PropertyFactory.lineColor("#0D47A1"), PropertyFactory.lineWidth(9f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
            style.addLayer(LineLayer("nav-route-line", SRC_ROUTE).withProperties(
                PropertyFactory.lineColor("#2979FF"), PropertyFactory.lineWidth(6f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
            style.addLayer(CircleLayer("nav-cam", SRC_CAM).withProperties(
                PropertyFactory.circleRadius(7f), PropertyFactory.circleColor("#F59E0B"),
                PropertyFactory.circleStrokeColor("#7C2D12"), PropertyFactory.circleStrokeWidth(2.5f)))
            style.addLayer(CircleLayer("nav-dest", SRC_DEST).withProperties(
                PropertyFactory.circleRadius(9f), PropertyFactory.circleColor("#E53935"),
                PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(3f)))
            style.addLayer(CircleLayer("nav-me", SRC_ME).withProperties(
                PropertyFactory.circleRadius(8f), PropertyFactory.circleColor("#1E88E5"),
                PropertyFactory.circleStrokeColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(3f)))
            styleReady = true
            onInfo("Style: ${style.layers.size} lớp, nguồn: ${style.sources.joinToString { it.id }}")
        }
    }

    // Tuyến: vẽ lại khi đổi và thu phóng cho vừa cả tuyến (khi đang chạy, camera bám xe sẽ chiếm lại ở lần GPS kế tiếp).
    LaunchedEffect(styleReady, route) {
        val m = map ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        val src = m.style?.getSourceAs<GeoJsonSource>(SRC_ROUTE) ?: return@LaunchedEffect
        if (route == null) { src.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>())); return@LaunchedEffect }
        src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(route.pts.map { Point.fromLngLat(it.lng, it.lat) })))
        if (route.pts.size >= 2) {
            val b = LatLngBounds.Builder().includes(route.pts.map { LatLng(it.lat, it.lng) }).build()
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(b, 140), 800)
        }
    }

    LaunchedEffect(styleReady, cams) {
        val m = map ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        val src = m.style?.getSourceAs<GeoJsonSource>(SRC_CAM) ?: return@LaunchedEffect
        src.setGeoJson(FeatureCollection.fromFeatures(cams.map { Feature.fromGeometry(Point.fromLngLat(it.pt.lng, it.pt.lat)) }))
    }

    LaunchedEffect(styleReady, dest) {
        val m = map ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        val src = m.style?.getSourceAs<GeoJsonSource>(SRC_DEST) ?: return@LaunchedEffect
        if (dest == null) src.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        else src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(dest.lng, dest.lat)))
    }

    var centeredOnce by remember { mutableStateOf(false) }
    LaunchedEffect(styleReady, fix) {
        val m = map ?: return@LaunchedEffect
        if (!styleReady || fix == null) return@LaunchedEffect
        m.style?.getSourceAs<GeoJsonSource>(SRC_ME)?.setGeoJson(Feature.fromGeometry(Point.fromLngLat(fix.pt.lng, fix.pt.lat)))
        val target = LatLng(fix.pt.lat, fix.pt.lng)
        if (follow) {
            val cp = CameraPosition.Builder().target(target).zoom(17.0).tilt(45.0)
            if (fix.bearing >= 0f) cp.bearing(fix.bearing.toDouble())
            m.animateCamera(CameraUpdateFactory.newCameraPosition(cp.build()), 900)
        } else if (!centeredOnce) {
            centeredOnce = true
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(target, 15.0), 800)
        }
    }

    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
}
