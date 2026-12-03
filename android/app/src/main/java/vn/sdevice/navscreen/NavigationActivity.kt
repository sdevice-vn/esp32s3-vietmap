package vn.sdevice.navscreen

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.mapbox.api.directions.v5.models.BannerInstructions
import com.mapbox.api.directions.v5.models.DirectionsResponse
import com.mapbox.api.directions.v5.models.DirectionsRoute
import com.mapbox.geojson.Point
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import vn.vietmap.services.android.navigation.ui.v5.route.NavigationMapRoute
import vn.vietmap.services.android.navigation.ui.v5.camera.CameraOverviewCancelableCallback
import vn.vietmap.services.android.navigation.ui.v5.listeners.BannerInstructionsListener
import vn.vietmap.services.android.navigation.ui.v5.listeners.NavigationListener
import vn.vietmap.services.android.navigation.ui.v5.listeners.SpeechAnnouncementListener
import vn.vietmap.services.android.navigation.ui.v5.voice.NavigationSpeechPlayer
import vn.vietmap.services.android.navigation.ui.v5.voice.SpeechAnnouncement
import vn.vietmap.services.android.navigation.ui.v5.voice.SpeechPlayer
import vn.vietmap.services.android.navigation.ui.v5.voice.SpeechPlayerProvider
import vn.vietmap.vietmapsdk.location.engine.LocationEngine
import vn.vietmap.services.android.navigation.v5.location.engine.LocationEngineProvider
import vn.vietmap.services.android.navigation.v5.milestone.Milestone
import vn.vietmap.services.android.navigation.v5.milestone.MilestoneEventListener
import vn.vietmap.services.android.navigation.v5.milestone.VoiceInstructionMilestone
import vn.vietmap.services.android.navigation.v5.navigation.NavigationEventListener
import vn.vietmap.services.android.navigation.v5.navigation.VietmapNavigation
import vn.vietmap.services.android.navigation.v5.navigation.VietmapNavigationOptions
import vn.vietmap.services.android.navigation.v5.offroute.OffRouteListener
import vn.vietmap.services.android.navigation.v5.route.FasterRouteListener
import vn.vietmap.services.android.navigation.v5.route.NavigationRoute
import vn.vietmap.services.android.navigation.v5.routeprogress.ProgressChangeListener
import vn.vietmap.services.android.navigation.v5.routeprogress.RouteProgress
import vn.vietmap.services.android.navigation.v5.snap.SnapToRoute
import vn.vietmap.services.android.navigation.v5.utils.RouteUtils
import vn.vietmap.vietmapsdk.Vietmap
import vn.vietmap.vietmapsdk.annotations.Marker
import vn.vietmap.vietmapsdk.annotations.MarkerOptions
import vn.vietmap.vietmapsdk.camera.CameraPosition
import vn.vietmap.vietmapsdk.camera.CameraUpdateFactory
import vn.vietmap.vietmapsdk.geometry.LatLng
import vn.vietmap.vietmapsdk.geometry.LatLngBounds
import vn.vietmap.vietmapsdk.location.LocationComponent
import vn.vietmap.vietmapsdk.location.LocationComponentActivationOptions
import vn.vietmap.vietmapsdk.location.modes.CameraMode
import vn.vietmap.vietmapsdk.location.modes.RenderMode
import vn.vietmap.vietmapsdk.maps.MapView
import vn.vietmap.vietmapsdk.maps.OnMapReadyCallback
import vn.vietmap.vietmapsdk.maps.Style
import vn.vietmap.vietmapsdk.maps.VietMapGL
import vn.vietmap.vietmapsdk.maps.VietMapGLOptions
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

/**
 * Bản đồ VietMap và dẫn đường từng bước. BLE chạy trong NavService; màn hình bản đồ chỉ phát
 * sự kiện tiến trình dẫn đường sang VietMapBridge để NavService đóng gói JSON gửi tới ESP32.
 */
class NavigationActivity : ComponentActivity(), OnMapReadyCallback,
    ProgressChangeListener, OffRouteListener, MilestoneEventListener,
    NavigationEventListener, NavigationListener, FasterRouteListener,
    SpeechAnnouncementListener, BannerInstructionsListener,
    VietMapGL.OnMapLongClickListener, VietMapGL.OnMapClickListener {

    private lateinit var root: FrameLayout
    private lateinit var mapView: MapView
    private var map: VietMapGL? = null
    private var locationComponent: LocationComponent? = null
    private var locationEngine: LocationEngine? = null
    private var navigation: VietmapNavigation? = null
    private var mapRoute: NavigationMapRoute? = null
    private var currentRoute: DirectionsRoute? = null
    private var routes: List<DirectionsRoute> = emptyList()
    private var routeProgress: RouteProgress? = null
    private var speechProvider: SpeechPlayerProvider? = null
    private var speechPlayer: SpeechPlayer? = null
    private val snapEngine = SnapToRoute()
    private val routeUtils = RouteUtils()
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var origin: Point? = null
    private var destination: Point? = null
    private var lastLocation: Location? = null
    private var destinationMarker: Marker? = null
    private var buildingRoute = false
    private var navigating = false
    private var navigationCanceled = false
    private var overviewing = false
    private var voiceEnabled = true
    private var cameraZoom = 18.0
    private var cameraTilt = 0.0
    private var currentInstruction = "Đang xác định vị trí…"
    private var currentDistance = 0
    private var destinationName = ""

    private lateinit var searchInput: EditText
    private lateinit var searchButton: Button
    private lateinit var searchProgress: ProgressBar
    private lateinit var suggestionPanel: LinearLayout
    private lateinit var statusLabel: TextView
    private lateinit var instructionLabel: TextView
    private lateinit var distanceLabel: TextView
    private lateinit var speedLabel: TextView
    private lateinit var limitLabel: TextView
    private lateinit var destinationLabel: TextView
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var voiceButton: Button
    private var searchJob: kotlinx.coroutines.Job? = null

    private val servicesKey: String get() = ApiKeys.apiKey(this)
    private val tileKey: String get() = ApiKeys.tileKey(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must be called before super.onCreate according to VIETMAP SDK guidance.
        Vietmap.getInstance(this)
        super.onCreate(savedInstanceState)
        // Keep the map controls below the status bar on Android 15+ (targetSdk 35).
        WindowCompat.setDecorFitsSystemWindows(window, true)
        if (servicesKey.isBlank() || tileKey.isBlank()) {
            Toast.makeText(this, "Vui lòng nhập Services API key và Tile key trong Cài đặt trước.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (!hasLocationPermission()) {
            Toast.makeText(this, "Cần cấp quyền vị trí để sử dụng bản đồ và dẫn đường.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        buildLayout()
        initNavigationEngine()
        mapView.getMapAsync(this)
        locateCurrentPosition(showToast = false)
    }

    private fun buildLayout() {
        root = FrameLayout(this).apply { setBackgroundColor(AndroidColor.rgb(9, 16, 27)) }
        mapView = MapView(this, VietMapGLOptions.createFromAttributes(this).compassEnabled(false))
        mapView.onCreate(savedInstanceState)
        root.addView(mapView, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(8))
            background = rounded(AndroidColor.rgb(15, 25, 40), 18)
        }
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        searchInput = EditText(this).apply {
            hint = "Tìm địa chỉ, địa điểm…"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(AndroidColor.WHITE)
            setHintTextColor(AndroidColor.LTGRAY)
            setPadding(dp(12), 0, dp(8), 0)
            background = rounded(AndroidColor.rgb(31, 44, 63), 12)
        }
        searchButton = Button(this).apply { text = "Tìm"; isAllCaps = false }
        searchProgress = ProgressBar(this).apply { visibility = View.GONE; isIndeterminate = true }
        searchRow.addView(searchInput, LinearLayout.LayoutParams(0, dp(48), 1f))
        searchRow.addView(searchButton, LinearLayout.LayoutParams(dp(70), dp(48)))
        searchRow.addView(searchProgress, LinearLayout.LayoutParams(dp(28), dp(28)))
        top.addView(searchRow)
        destinationLabel = TextView(this).apply {
            text = "Chọn điểm đến bằng tìm kiếm hoặc nhấn giữ trên bản đồ"
            textSize = 12f; setTextColor(AndroidColor.LTGRAY); setPadding(dp(4), dp(7), dp(4), 0)
        }
        top.addView(destinationLabel)
        root.addView(top, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(dp(10), dp(10), dp(10), 0)
        })

        suggestionPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = rounded(AndroidColor.rgb(19, 31, 48), 14)
            visibility = View.GONE
        }
        root.addView(suggestionPanel, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(dp(12), dp(86), dp(12), 0)
        })

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
            background = rounded(AndroidColor.rgb(15, 25, 40), 20)
        }
        statusLabel = TextView(this).apply { text = "Đang tải bản đồ…"; textSize = 12f; setTextColor(AndroidColor.rgb(53, 198, 208)) }
        instructionLabel = TextView(this).apply { text = "Chưa có chỉ dẫn"; textSize = 19f; setTextColor(AndroidColor.WHITE); setTypeface(null, android.graphics.Typeface.BOLD) }
        distanceLabel = TextView(this).apply { text = ""; textSize = 13f; setTextColor(AndroidColor.LTGRAY) }
        val metricRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        speedLabel = TextView(this).apply { text = "-- km/h"; textSize = 26f; setTextColor(AndroidColor.WHITE); setTypeface(null, android.graphics.Typeface.BOLD) }
        limitLabel = TextView(this).apply { text = "Giới hạn: --"; textSize = 14f; setTextColor(AndroidColor.LTGRAY); gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        metricRow.addView(speedLabel, LinearLayout.LayoutParams(0, dp(42), 1f))
        metricRow.addView(limitLabel, LinearLayout.LayoutParams(0, dp(42), 1f))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        startButton = Button(this).apply { text = "Bắt đầu"; isAllCaps = false; isEnabled = false }
        stopButton = Button(this).apply { text = "Kết thúc"; isAllCaps = false; visibility = View.GONE }
        voiceButton = Button(this).apply { text = "Âm thanh: bật"; isAllCaps = false }
        val overviewButton = Button(this).apply { text = "Tổng quan"; isAllCaps = false }
        val centerButton = Button(this).apply { text = "Vị trí"; isAllCaps = false }
        actions.addView(startButton, LinearLayout.LayoutParams(0, dp(46), 1.2f))
        actions.addView(stopButton, LinearLayout.LayoutParams(0, dp(46), 1f))
        actions.addView(voiceButton, LinearLayout.LayoutParams(0, dp(46), 1f))
        bottom.addView(statusLabel)
        bottom.addView(instructionLabel, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) })
        bottom.addView(distanceLabel)
        bottom.addView(metricRow)
        bottom.addView(actions)
        val secondary = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        secondary.addView(overviewButton)
        secondary.addView(centerButton)
        bottom.addView(secondary)
        root.addView(bottom, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(10), 0, dp(10), dp(10))
        })

        searchButton.setOnClickListener { search(searchInput.text.toString()) }
        searchInput.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { search(searchInput.text.toString()); true } else false
        }
        searchInput.addTextChangedListener(SimpleTextWatcher { query ->
            if (query.trim().length >= 2) {
                searchJob?.cancel()
                searchJob = uiScope.launch {
                    delay(350)
                    autocomplete(query.trim())
                }
            } else suggestionPanel.visibility = View.GONE
        })
        startButton.setOnClickListener { startNavigation() }
        stopButton.setOnClickListener { stopNavigation() }
        voiceButton.setOnClickListener {
            voiceEnabled = !voiceEnabled
            voiceButton.text = if (voiceEnabled) "Âm thanh: bật" else "Âm thanh: tắt"
        }
        overviewButton.setOnClickListener { showRouteOverview() }
        centerButton.setOnClickListener { recenter() }
        setContentView(root)
    }

    private fun initNavigationEngine() {
        locationEngine = LocationEngineProvider.getBestLocationEngine(this)
        speechProvider = SpeechPlayerProvider(this, "vi", true)
        speechPlayer = NavigationSpeechPlayer(speechProvider)
        navigation = VietmapNavigation(this, VietmapNavigationOptions.builder().build(), locationEngine!!)
    }

    override fun onMapReady(vietMap: VietMapGL) {
        map = vietMap
        val styleUrl = Uri.parse("https://maps.vietmap.vn/api/maps/light/styles.json")
            .buildUpon().appendQueryParameter("apikey", tileKey).build().toString()
        vietMap.setStyle(Style.Builder().fromUri(styleUrl)) { style ->
            if (style == null) {
                statusLabel.text = "Không tải được bản đồ. Kiểm tra Tile key và kết nối mạng."
                return@setStyle
            }
            enableLocationComponent(style)
            mapRoute = NavigationMapRoute(mapView, vietMap, "boundary_province")
            mapRoute?.setOnRouteSelectionChangeListener { selectedRoute ->
                currentRoute = selectedRoute
                startButton.isEnabled = true
                statusLabel.text = "Đã chọn tuyến khác · ${formatRouteSummary(selectedRoute)}"
                fitRouteOnMap(selectedRoute)
            }
            statusLabel.text = "Bản đồ sẵn sàng · Đang chờ điểm đến"
        }
        vietMap.addOnMapClickListener(this)
        vietMap.addOnMapLongClickListener(this)
    }

    @SuppressLint("MissingPermission")
    private fun enableLocationComponent(style: Style) {
        if (!hasLocationPermission()) return
        try {
            val component = map?.locationComponent ?: return
            component.activateLocationComponent(LocationComponentActivationOptions.builder(this, style).build())
            component.isLocationComponentEnabled = true
            component.cameraMode = CameraMode.TRACKING_GPS_NORTH
            component.renderMode = RenderMode.GPS
            component.locationEngine = locationEngine
            component.zoomWhileTracking(18.0)
            locationComponent = component
        } catch (e: Exception) {
            statusLabel.text = "Không khởi tạo được vị trí: ${e.localizedMessage ?: "lỗi SDK"}"
        }
    }

    private fun search(query: String) {
        if (query.trim().length < 2) {
            Toast.makeText(this, "Nhập ít nhất 2 ký tự để tìm kiếm.", Toast.LENGTH_SHORT).show()
            return
        }
        suggestionPanel.visibility = View.VISIBLE
        suggestionPanel.removeAllViews()
        suggestionPanel.addView(TextView(this).apply { text = "Đang tìm địa điểm…"; setTextColor(AndroidColor.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10)) })
        uiScope.launch { autocomplete(query.trim()) }
    }

    private suspend fun autocomplete(query: String) {
        if (servicesKey.isBlank()) return
        val focus = lastLocation?.let { "${it.latitude},${it.longitude}" }
        searchProgress.visibility = View.VISIBLE
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse("https://maps.vietmap.vn/api/autocomplete/v4").buildUpon()
                    .appendQueryParameter("apikey", servicesKey)
                    .appendQueryParameter("text", query)
                    .appendQueryParameter("display_type", "5")
                    .apply { if (focus != null) appendQueryParameter("focus", focus) }
                    .build().toString()
                val array = JSONArray(httpGet(uri))
                buildList {
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val refId = item.optString("ref_id")
                        val display = item.optString("display")
                        if (refId.isNotBlank() && display.isNotBlank()) add(SearchHit(refId, display))
                    }
                }
            }
        }
        searchProgress.visibility = View.GONE
        result.onSuccess { hits ->
            suggestionPanel.removeAllViews()
            if (hits.isEmpty()) {
                suggestionPanel.addView(TextView(this).apply { text = "Không tìm thấy địa điểm."; setTextColor(AndroidColor.WHITE); setPadding(dp(10), dp(12), dp(10), dp(12)) })
            } else {
                hits.take(7).forEach { hit ->
                    val item = TextView(this).apply {
                        text = hit.display
                        textSize = 14f
                        setTextColor(AndroidColor.WHITE)
                        setPadding(dp(10), dp(12), dp(10), dp(12))
                        setOnClickListener { selectSearchHit(hit) }
                    }
                    suggestionPanel.addView(item)
                    val divider = View(this).apply { setBackgroundColor(AndroidColor.rgb(42, 57, 76)) }
                    suggestionPanel.addView(divider, LinearLayout.LayoutParams(-1, dp(1)))
                }
            }
            suggestionPanel.visibility = View.VISIBLE
        }.onFailure {
            suggestionPanel.removeAllViews()
            suggestionPanel.addView(TextView(this).apply {
                text = "Lỗi tìm kiếm: ${it.localizedMessage ?: "không kết nối được VietMap"}"
                setTextColor(AndroidColor.rgb(255, 170, 120)); setPadding(dp(10), dp(12), dp(10), dp(12))
            })
            suggestionPanel.visibility = View.VISIBLE
        }
    }

    private fun selectSearchHit(hit: SearchHit) {
        uiScope.launch {
            suggestionPanel.visibility = View.GONE
            searchProgress.visibility = View.VISIBLE
            val details = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse("https://maps.vietmap.vn/api/place/v4").buildUpon()
                        .appendQueryParameter("apikey", servicesKey)
                        .appendQueryParameter("refid", hit.refId).build().toString()
                    JSONObject(httpGet(uri))
                }
            }
            searchProgress.visibility = View.GONE
            details.onSuccess { place ->
                val lat = place.optDouble("lat", Double.NaN)
                val lng = place.optDouble("lng", Double.NaN)
                if (!lat.isFinite() || !lng.isFinite()) {
                    Toast.makeText(this@NavigationActivity, "VietMap không trả về tọa độ địa điểm.", Toast.LENGTH_LONG).show()
                    return@onSuccess
                }
                map?.removeMarker(destinationMarker)
                destination = Point.fromLngLat(lng, lat)
                destinationName = place.optString("display", hit.display)
                destinationLabel.text = "Đến: $destinationName"
                destinationMarker = map?.addMarker(MarkerOptions().position(LatLng(lat, lng)))
                requestRoute()
            }.onFailure {
                Toast.makeText(this@NavigationActivity, "Không lấy được chi tiết địa điểm: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun locateCurrentPosition(showToast: Boolean = true, thenRoute: Boolean = false) {
        if (!hasLocationPermission()) return
        fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    lastLocation = loc
                    origin = Point.fromLngLat(loc.longitude, loc.latitude)
                    if (showToast) Toast.makeText(this, "Đã cập nhật vị trí GPS.", Toast.LENGTH_SHORT).show()
                    if (thenRoute) requestRoute()
                } else if (showToast) {
                    Toast.makeText(this, "Chưa nhận được GPS. Hãy ra nơi thoáng và thử lại.", Toast.LENGTH_LONG).show()
                }
            }
            .addOnFailureListener { if (showToast) Toast.makeText(this, "Lỗi GPS: ${it.localizedMessage}", Toast.LENGTH_LONG).show() }
    }

    private fun requestRoute(startAfterPreview: Boolean = false) {
        val dest = destination ?: return
        if (buildingRoute) return
        buildingRoute = true
        statusLabel.text = "Đang tính lộ trình…"
        locateOriginThen { startRouteRequest(dest, startAfterPreview) }
    }

    @SuppressLint("MissingPermission")
    private fun locateOriginThen(next: () -> Unit) {
        val loc = lastLocation
        if (loc != null && System.currentTimeMillis() - loc.time < 15000) {
            origin = Point.fromLngLat(loc.longitude, loc.latitude)
            next()
            return
        }
        if (!hasLocationPermission()) {
            buildingRoute = false
            statusLabel.text = "Thiếu quyền vị trí"
            return
        }
        fused.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { location ->
                if (location == null) {
                    buildingRoute = false
                    statusLabel.text = "Chưa xác định được GPS. Hãy thử lại ngoài trời."
                } else {
                    lastLocation = location
                    origin = Point.fromLngLat(location.longitude, location.latitude)
                    next()
                }
            }
            .addOnFailureListener {
                buildingRoute = false
                statusLabel.text = "Không lấy được GPS: ${it.localizedMessage}"
            }
    }

    private fun startRouteRequest(dest: Point, startAfterPreview: Boolean) {
        val start = origin
        if (start == null) {
            buildingRoute = false
            statusLabel.text = "Chưa có vị trí xuất phát"
            return
        }
        val heading = lastLocation?.takeIf { it.hasBearing() }?.bearing?.toDouble()
        val bearingTolerance = heading?.let { 90.0 }
        NavigationRoute.builder(this)
            .apikey(servicesKey)
            .origin(start, heading, bearingTolerance)
            .destination(dest, heading, bearingTolerance)
            .build()
            .getRoute(object : Callback<DirectionsResponse> {
                override fun onResponse(call: Call<DirectionsResponse>, response: Response<DirectionsResponse>) {
                    buildingRoute = false
                    val body = response.body()
                    routes = body?.routes().orEmpty()
                    if (!response.isSuccessful || routes.isEmpty()) {
                        statusLabel.text = "Không tìm được tuyến đường (${response.code()})."
                        Toast.makeText(this@NavigationActivity, "Không có lộ trình phù hợp. Kiểm tra loại key/quota VietMap.", Toast.LENGTH_LONG).show()
                        return
                    }
                    currentRoute = routes.first()
                    mapRoute?.removeRoute()
                    if (routes.size > 1) mapRoute?.addRoutes(routes) else mapRoute?.addRoute(currentRoute)
                    startButton.isEnabled = true
                    startButton.text = "Bắt đầu dẫn đường"
                    stopButton.visibility = View.GONE
                    statusLabel.text = "Đã tìm thấy ${routes.size} lựa chọn · ${formatRouteSummary(currentRoute)}"
                    instructionLabel.text = "Sẵn sàng dẫn đường"
                    distanceLabel.text = destinationName
                    fitRouteOnMap(currentRoute)
                    if (startAfterPreview) startNavigation()
                }

                override fun onFailure(call: Call<DirectionsResponse>, throwable: Throwable) {
                    buildingRoute = false
                    statusLabel.text = "Lỗi định tuyến: ${throwable.localizedMessage ?: "không rõ nguyên nhân"}"
                }
            })
    }

    private fun formatRouteSummary(route: DirectionsRoute?): String {
        route ?: return ""
        val km = String.format("%.1f km", (route.distance() ?: 0.0) / 1000.0)
        val minutes = (((route.duration() ?: 0.0) / 60.0).roundToInt()).coerceAtLeast(1)
        return "$km · khoảng $minutes phút"
    }

    private fun fitRouteOnMap(route: DirectionsRoute?) {
        val points = route?.routeOptions()?.coordinates() ?: return
        if (points.size < 2) return
        val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.latitude(), it.longitude()) }).build()
        try { map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, dp(45), dp(210), dp(45), dp(260)), 900) } catch (_: Exception) { }
    }

    private fun startNavigation() {
        val route = currentRoute ?: return
        val nav = navigation ?: return
        navigating = true
        navigationCanceled = false
        overviewing = false
        cameraZoom = 19.0
        cameraTilt = 55.0
        locationComponent?.cameraMode = CameraMode.TRACKING_GPS_NORTH
        locationComponent?.locationEngine = null
        nav.addNavigationEventListener(this)
        nav.addFasterRouteListener(this)
        nav.addMilestoneEventListener(this)
        nav.addOffRouteListener(this)
        nav.addProgressChangeListener(this)
        nav.snapEngine = snapEngine
        nav.startNavigation(route)
        startButton.visibility = View.GONE
        stopButton.visibility = View.VISIBLE
        statusLabel.text = "ĐANG DẪN ĐƯỜNG · Dữ liệu được gửi đến ESP32 khi BLE đã kết nối"
        instructionLabel.text = "Bắt đầu hành trình"
    }

    private fun stopNavigation() {
        navigationCanceled = true
        navigating = false
        navigation?.let { nav ->
            runCatching { nav.stopNavigation() }
            runCatching { nav.removeFasterRouteListener(this) }
            runCatching { nav.removeMilestoneEventListener(this) }
            runCatching { nav.removeNavigationEventListener(this) }
            runCatching { nav.removeOffRouteListener(this) }
            runCatching { nav.removeProgressChangeListener(this) }
        }
        locationComponent?.locationEngine = locationEngine
        NavHub.resetNav()
        startButton.visibility = View.VISIBLE
        startButton.isEnabled = currentRoute != null
        stopButton.visibility = View.GONE
        statusLabel.text = "Đã kết thúc dẫn đường"
        instructionLabel.text = "Chưa có chỉ dẫn"
        distanceLabel.text = destinationName
    }

    private fun showRouteOverview() {
        val route = currentRoute ?: return
        overviewing = true
        fitRouteOnMap(route)
    }

    private fun recenter() {
        overviewing = false
        val loc = lastLocation ?: return locateCurrentPosition()
        map?.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(loc.latitude, loc.longitude)).zoom(if (navigating) 19.0 else 17.5)
                    .tilt(if (navigating) 55.0 else 0.0).bearing(if (navigating) loc.bearing.toDouble() else 0.0).build()
            ), 500
        )
    }

    override fun onMapClick(point: LatLng): Boolean = false

    override fun onMapLongClick(point: LatLng): Boolean {
        map?.removeMarker(destinationMarker)
        destination = Point.fromLngLat(point.longitude, point.latitude)
        destinationName = "Điểm đã chọn trên bản đồ"
        destinationLabel.text = "Đến: $destinationName"
        destinationMarker = map?.addMarker(MarkerOptions().position(point))
        suggestionPanel.visibility = View.GONE
        requestRoute()
        return true
    }

    override fun onProgressChange(location: Location?, progress: RouteProgress?) {
        if (navigationCanceled || location == null || progress == null) return
        lastLocation = location
        routeProgress = progress
        val stepProgress = progress.currentLegProgress()?.currentStepProgress()
        val distance = (stepProgress?.distanceRemaining() ?: progress.stepDistanceRemaining()).toDouble().roundToInt().coerceAtLeast(0)
        val banner = progress.currentLegProgress()?.currentStep()?.bannerInstructions()?.firstOrNull()
        val primary = banner?.primary()
        val maneuverType = primary?.type()
        val modifier = primary?.modifier()
        val text = primary?.text().orEmpty().ifBlank { progress.currentLegProgress()?.currentStep()?.name().orEmpty() }
        currentInstruction = text.ifBlank { "Tiếp tục đi theo tuyến đường" }
        currentDistance = distance
        VietMapBridge.onTurn(distance.toDouble(), text, maneuverType, modifier)
        if (location.hasSpeed()) VietMapBridge.onGpsSpeed((location.speed * 3.6f).roundToInt())

        runOnUiThread {
            instructionLabel.text = currentInstruction
            distanceLabel.text = "Còn ${formatDistance(distance)} đến thao tác tiếp theo"
            speedLabel.text = if (location.hasSpeed()) "${(location.speed * 3.6f).roundToInt()} km/h" else "-- km/h"
            val speed = if (location.hasSpeed()) location.speed * 3.6f else -1f
            val limit = NavHub.sdkLimit.takeIf { it > 0 } ?: NavHub.manualLimit.value
            limitLabel.text = if (limit > 0) "Giới hạn: $limit km/h" else "Giới hạn: --"
            speedLabel.setTextColor(if (limit > 0 && speed > limit) AndroidColor.rgb(255, 90, 90) else AndroidColor.WHITE)
        }
        if (!overviewing) {
            map?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(location.latitude, location.longitude)).zoom(cameraZoom)
                        .tilt(cameraTilt).bearing(location.bearing.toDouble()).build()
                ), 700
            )
        }
    }

    override fun onMilestoneEvent(progress: RouteProgress?, instruction: String?, milestone: Milestone?) {
        if (voiceEnabled && milestone is VoiceInstructionMilestone) {
            runCatching {
                val announcement = SpeechAnnouncement.builder().voiceInstructionMilestone(milestone).build()
                speechPlayer?.play(announcement)
            }
        }
        if (progress != null && milestone != null && routeUtils.isArrivalEvent(progress, milestone)) {
            runOnUiThread { Toast.makeText(this, "Đã đến nơi.", Toast.LENGTH_LONG).show() }
            stopNavigation()
        }
    }

    override fun onRunning(running: Boolean) {
        runOnUiThread { if (running) statusLabel.text = "ĐANG DẪN ĐƯỜNG" }
    }

    override fun onCancelNavigation() {
        runOnUiThread {
            statusLabel.text = "Dẫn đường đã bị hủy"
            if (navigating) finishNavigationUiState()
        }
    }

    override fun onNavigationFinished() {
        runOnUiThread {
            statusLabel.text = "Đã kết thúc hành trình"
            if (navigating) finishNavigationUiState()
        }
    }

    override fun onNavigationRunning() { runOnUiThread { statusLabel.text = "ĐANG DẪN ĐƯỜNG" } }

    private fun finishNavigationUiState() {
        navigating = false
        navigationCanceled = true
        navigation?.let { nav ->
            runCatching { nav.removeFasterRouteListener(this) }
            runCatching { nav.removeMilestoneEventListener(this) }
            runCatching { nav.removeNavigationEventListener(this) }
            runCatching { nav.removeOffRouteListener(this) }
            runCatching { nav.removeProgressChangeListener(this) }
        }
        locationComponent?.locationEngine = locationEngine
        NavHub.resetNav()
        startButton.visibility = View.VISIBLE
        startButton.isEnabled = currentRoute != null
        stopButton.visibility = View.GONE
    }

    override fun fasterRouteFound(route: DirectionsRoute?) {
        route ?: return
        currentRoute = route
        runOnUiThread { statusLabel.text = "Đã tìm thấy tuyến nhanh hơn" }
    }

    override fun willVoice(announcement: SpeechAnnouncement?): SpeechAnnouncement? = if (voiceEnabled) announcement else null
    override fun willDisplay(instruction: BannerInstructions?): BannerInstructions? = instruction
    override fun allowRerouteFrom(point: Point?): Boolean = true

    override fun onOffRoute(point: Point?) {
        point ?: return
        if (buildingRoute || !navigating) return
        buildingRoute = true
        origin = point
        runOnUiThread { statusLabel.text = "Lệch khỏi lộ trình · Đang tìm đường mới…" }
        // Stop the old route session before replacing it; otherwise the SDK may keep
        // duplicate progress listeners attached to the old route.
        navigation?.let { nav ->
            runCatching { nav.stopNavigation() }
            runCatching { nav.removeFasterRouteListener(this) }
            runCatching { nav.removeMilestoneEventListener(this) }
            runCatching { nav.removeNavigationEventListener(this) }
            runCatching { nav.removeOffRouteListener(this) }
            runCatching { nav.removeProgressChangeListener(this) }
        }
        navigating = false
        locationComponent?.locationEngine = locationEngine
        val dest = destination
        if (dest != null) startRouteRequest(dest, startAfterPreview = true) else buildingRoute = false
    }

    override fun onRerouteAlong(route: DirectionsRoute?) {
        if (route != null) {
            currentRoute = route
            runOnUiThread { mapRoute?.removeRoute(); mapRoute?.addRoute(route); statusLabel.text = "Đã cập nhật lộ trình" }
        }
    }

    override fun onFailedReroute(message: String?) {
        runOnUiThread { statusLabel.text = "Không thể tìm tuyến thay thế: ${message ?: "thử lại sau"}" }
    }

    override fun onArrival() {
        runOnUiThread { Toast.makeText(this, "Đã đến điểm đến.", Toast.LENGTH_LONG).show() }
        stopNavigation()
    }

    override fun onResume() { super.onResume(); if (::mapView.isInitialized) mapView.onResume() }
    override fun onStart() { super.onStart(); if (::mapView.isInitialized) mapView.onStart() }
    override fun onPause() { if (::mapView.isInitialized) mapView.onPause(); super.onPause() }
    override fun onStop() { if (::mapView.isInitialized) mapView.onStop(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) {
        if (::mapView.isInitialized) mapView.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }
    override fun onLowMemory() { super.onLowMemory(); if (::mapView.isInitialized) mapView.onLowMemory() }
    override fun onDestroy() {
        if (navigating) stopNavigation()
        uiScope.cancel()
        if (::mapView.isInitialized) mapView.onDestroy()
        super.onDestroy()
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun httpGet(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10000
        connection.readTimeout = 15000
        connection.setRequestProperty("Accept", "application/json")
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${body.take(220)}")
            body
        } finally { connection.disconnect() }
    }

    private fun formatDistance(m: Int): String = if (m >= 1000) String.format("%.1f km", m / 1000.0) else "$m m"
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
    private fun rounded(color: Int, radiusDp: Int): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

    private data class SearchHit(val refId: String, val display: String)
}

private class SimpleTextWatcher(private val changed: (String) -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(s?.toString().orEmpty()) }
    override fun afterTextChanged(s: android.text.Editable?) = Unit
}
