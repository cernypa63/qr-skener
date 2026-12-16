package cz.pavel.gpshud

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class OverlayService : Service(), LocationListener {

    companion object {
        const val ACTION_START = "cz.pavel.gpshud.ACTION_START"
        const val ACTION_STOP = "cz.pavel.gpshud.ACTION_STOP"
        private const val CHANNEL_ID = "gps_hud_channel"
        private const val NOTIFICATION_ID = 1001
        private const val NMEA_FRESH_MS = 5_000L
        private const val GPS_STALE_MS = 10_000L

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager

    private var overlayView: LinearLayout? = null
    private var contentContainer: LinearLayout? = null
    private var speedText: TextView? = null
    private var speedUnitText: TextView? = null
    private var dividerView: View? = null
    private var altText: TextView? = null
    private var altUnitText: TextView? = null
    private var closeButton: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var backgroundDrawable: GradientDrawable? = null

    private var lastLocation: Location? = null
    private var latestNmeaMsl: Double? = null
    private var latestNmeaTimeMs: Long = 0L
    private var lastNotifUpdateMs: Long = 0L
    private var currentSettings: HudSettings = HudSettings()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val staleFixRunnable = Runnable {
        clearFixState(altLabel = "--", notifText = "Čekám na signál GPS…")
    }

    private val nmeaListener = OnNmeaMessageListener { message, _ ->
        val msl = GpsCalculations.parseGgaMsl(message)
        if (msl != null) {
            latestNmeaMsl = msl
            latestNmeaTimeMs = System.currentTimeMillis()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        currentSettings = HudSettingsStore.load(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!hasLocationPermission()) {
            HudStateHolder.resetStopped("Chybí oprávnění k poloze (GPS).")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            HudStateHolder.resetStopped("Chybí oprávnění vykreslovat přes jiné aplikace.")
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Čekám na signál GPS…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (overlayView == null) {
            createOverlayView()
            startGpsUpdates()
            observeSettings()
        }

        HudStateHolder.update { it.copy(isRunning = true, errorMessage = null) }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        stopGpsUpdates()
        removeOverlayView()
        HudStateHolder.resetStopped()
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun observeSettings() {
        serviceScope.launch {
            HudSettingsStore.settings.collectLatest { settings ->
                currentSettings = settings
                applySettingsToOverlay(settings)
                lastLocation?.let { updateDisplayFromLocation(it, forceRecompute = true) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGpsUpdates() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locationManager.addNmeaListener(mainExecutor, nmeaListener)
            } else {
                @Suppress("DEPRECATION")
                locationManager.addNmeaListener(nmeaListener, Handler(Looper.getMainLooper()))
            }
        } catch (_: Exception) {
            // Some devices/emulators don't expose NMEA; fallback handles altitude.
        }

        try {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                1000L,
                0f,
                this,
                Looper.getMainLooper()
            )
        } catch (_: Exception) {
            HudStateHolder.resetStopped("GPS přijímač není dostupný.")
            stopSelf()
        }
    }

    private fun stopGpsUpdates() {
        mainHandler.removeCallbacks(staleFixRunnable)
        try {
            locationManager.removeUpdates(this)
        } catch (_: Exception) {
        }
        try {
            locationManager.removeNmeaListener(nmeaListener)
        } catch (_: Exception) {
        }
    }

    override fun onLocationChanged(location: Location) {
        mainHandler.removeCallbacks(staleFixRunnable)
        mainHandler.postDelayed(staleFixRunnable, GPS_STALE_MS)
        updateDisplayFromLocation(location, forceRecompute = false)
    }

    override fun onProviderEnabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            clearFixState(altLabel = "--", notifText = "Čekám na signál GPS…")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
    }

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            clearFixState(altLabel = "GPS vyp", notifText = "GPS je vypnuto")
        }
    }

    private fun clearFixState(altLabel: String, notifText: String) {
        mainHandler.removeCallbacks(staleFixRunnable)
        lastLocation = null
        latestNmeaMsl = null
        latestNmeaTimeMs = 0L
        speedText?.text = "--"
        altText?.text = altLabel
        HudStateHolder.update {
            it.copy(
                hasFix = false,
                speedKmh = 0,
                altitudeMeters = null,
                altitudeSource = AltitudeSource.NONE,
                accuracyMeters = null
            )
        }
        notificationManager.notify(NOTIFICATION_ID, buildNotification(notifText))
    }

    private fun updateDisplayFromLocation(location: Location, forceRecompute: Boolean) {
        val prev = if (forceRecompute) null else lastLocation
        val locationSpeed = if (location.hasSpeed()) location.speed else null
        val speedKmh = GpsCalculations.computeSpeedKmh(
            locationSpeedMs = locationSpeed,
            prevLat = prev?.latitude,
            prevLon = prev?.longitude,
            prevTimeMs = prev?.time,
            curLat = location.latitude,
            curLon = location.longitude,
            curTimeMs = location.time
        )

        val now = System.currentTimeMillis()
        val nmeaMsl = if (now - latestNmeaTimeMs <= NMEA_FRESH_MS) latestNmeaMsl else null
        val apiMsl = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude()) {
            location.mslAltitudeMeters
        } else {
            null
        }
        val wgs84Alt = if (location.hasAltitude()) location.altitude else null

        val resolvedAlt = GpsCalculations.resolveAltitudeMsl(
            nmeaMsl = nmeaMsl,
            apiMsl = apiMsl,
            wgs84Altitude = wgs84Alt,
            lat = location.latitude,
            lon = location.longitude,
            manualOffsetMeters = currentSettings.altitudeOffsetMeters
        )

        if (!forceRecompute) {
            lastLocation = location
        }

        speedText?.text = speedKmh.toString()
        altText?.text = resolvedAlt?.meters?.toString() ?: "--"

        HudStateHolder.update {
            it.copy(
                isRunning = true,
                hasFix = true,
                speedKmh = speedKmh,
                altitudeMeters = resolvedAlt?.meters,
                altitudeSource = resolvedAlt?.source ?: AltitudeSource.NONE,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else null
            )
        }

        if (now - lastNotifUpdateMs >= 2_000L) {
            lastNotifUpdateMs = now
            val altStr = resolvedAlt?.let { "${it.meters} m n. m." } ?: "-- m"
            notificationManager.notify(
                NOTIFICATION_ID,
                buildNotification("$speedKmh km/h  •  $altStr")
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOverlayView() {
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val bg = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.argb(64, 255, 255, 255))
        }
        backgroundDrawable = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(14), dp(8), dp(8), dp(8))
        }

        val speedRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val speedVal = makeShadowText("--", Color.WHITE, bold = true)
        val speedUnit = makeShadowText(" km/h", Color.parseColor("#CBD5E1"), bold = false)
        speedRow.addView(speedVal)
        speedRow.addView(speedUnit)

        val divider = View(this).apply {
            setBackgroundColor(Color.argb(90, 255, 255, 255))
        }

        val altRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val altVal = makeShadowText("--", Color.parseColor("#6EE7B7"), bold = true)
        val altUnit = makeShadowText(" m n. m.", Color.parseColor("#A7F3D0"), bold = false)
        altRow.addView(altVal)
        altRow.addView(altUnit)

        val content = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(speedRow)
            addView(divider)
            addView(altRow)
        }

        val closeBtn = TextView(this).apply {
            text = "×"
            setTextColor(Color.argb(200, 255, 255, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(6), dp(2))
            contentDescription = "Zavřít plovoucí okno"
            setOnClickListener { stopSelf() }
        }

        root.addView(content)
        root.addView(closeBtn)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = currentSettings.overlayX
            y = currentSettings.overlayY
        }

        root.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchStartX = 0f
            private var touchStartY = 0f
            private var dragged = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchStartX = event.rawX
                        touchStartY = event.rawY
                        dragged = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchStartX).toInt()
                        val dy = (event.rawY - touchStartY).toInt()
                        if (abs(dx) > 4 || abs(dy) > 4) dragged = true
                        params.x = startX + dx
                        params.y = startY + dy
                        windowManager.updateViewLayout(root, params)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (dragged) {
                            HudSettingsStore.update(this@OverlayService) {
                                it.copy(overlayX = params.x, overlayY = params.y)
                            }
                        }
                        return true
                    }
                }
                return false
            }
        })

        overlayView = root
        contentContainer = content
        speedText = speedVal
        speedUnitText = speedUnit
        dividerView = divider
        altText = altVal
        altUnitText = altUnit
        closeButton = closeBtn
        layoutParams = params

        applySettingsToOverlay(currentSettings)
        windowManager.addView(root, params)
    }

    private fun makeShadowText(initial: String, color: Int, bold: Boolean): TextView {
        return TextView(this).apply {
            text = initial
            setTextColor(color)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            setShadowLayer(4f, 0f, 1.5f, Color.argb(230, 0, 0, 0))
            includeFontPadding = false
        }
    }

    private fun applySettingsToOverlay(settings: HudSettings) {
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val alphaInt = (settings.backgroundAlpha.coerceIn(0f, 0.90f) * 255).toInt()
        backgroundDrawable?.setColor(Color.argb(alphaInt, 12, 18, 28))
        val strokeAlpha = if (alphaInt == 0) 0 else (alphaInt / 3).coerceAtLeast(30)
        backgroundDrawable?.setStroke(dp(1), Color.argb(strokeAlpha, 255, 255, 255))

        val (mainSp, unitSp) = when (settings.fontSizeLevel) {
            0 -> 20f to 11f
            2 -> 34f to 15f
            else -> 26f to 13f
        }
        speedText?.setTextSize(TypedValue.COMPLEX_UNIT_SP, mainSp)
        altText?.setTextSize(TypedValue.COMPLEX_UNIT_SP, mainSp)
        speedUnitText?.setTextSize(TypedValue.COMPLEX_UNIT_SP, unitSp)
        altUnitText?.setTextSize(TypedValue.COMPLEX_UNIT_SP, unitSp)

        contentContainer?.orientation = if (settings.horizontalLayout) {
            LinearLayout.HORIZONTAL
        } else {
            LinearLayout.VERTICAL
        }

        dividerView?.layoutParams = if (settings.horizontalLayout) {
            LinearLayout.LayoutParams(dp(1), dp(24)).apply {
                setMargins(dp(12), 0, dp(12), 0)
            }
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                setMargins(0, dp(4), 0, dp(4))
            }
        }
    }

    private fun removeOverlayView() {
        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Plovoucí okno GPS",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Zobrazuje aktuální rychlost a nadmořskou výšku z GPS"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hud)
            .setContentTitle("GPS Rychlost a Výška")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Zavřít okno", stopIntent)
            .build()
    }
}
