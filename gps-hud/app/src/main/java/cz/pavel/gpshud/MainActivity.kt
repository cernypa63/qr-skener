package cz.pavel.gpshud

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HudSettingsStore.load(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    secondary = Color(0xFF34D399),
                    background = Color(0xFF0F172A),
                    surface = Color(0xFF1E293B)
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    GpsHudScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GpsHudScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val liveState by HudStateHolder.state.collectAsState()
    val settings by HudSettingsStore.settings.collectAsState()

    fun checkLocation() = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    fun checkOverlay() = Settings.canDrawOverlays(context)

    fun checkNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    var hasLocation by remember { mutableStateOf(checkLocation()) }
    var hasOverlay by remember { mutableStateOf(checkOverlay()) }
    var hasNotifications by remember { mutableStateOf(checkNotifications()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasLocation = checkLocation()
                hasOverlay = checkOverlay()
                hasNotifications = checkNotifications()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasLocation = checkLocation()
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        hasNotifications = checkNotifications()
    }

    val canStart = hasLocation && hasOverlay

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("GPS Rychlost a Výška", fontWeight = FontWeight.SemiBold) }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            LiveStatusCard(liveState)

            Button(
                onClick = {
                    if (liveState.isRunning) {
                        OverlayService.stop(context)
                    } else if (canStart) {
                        OverlayService.start(context)
                    }
                },
                enabled = liveState.isRunning || canStart,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (liveState.isRunning) Color(0xFFDC2626) else Color(0xFF0284C7),
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = if (liveState.isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (liveState.isRunning) "Vypnout plovoucí okno" else "Zapnout plovoucí okno",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (liveState.errorMessage != null) {
                Text(
                    text = liveState.errorMessage ?: "",
                    color = Color(0xFFF87171),
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            if (!hasLocation || !hasOverlay || !hasNotifications) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Potřebná oprávnění",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        PermissionRow(
                            icon = Icons.Default.LocationOn,
                            title = "Poloha (GPS)",
                            subtitle = "Pro výpočet rychlosti a nadmořské výšky",
                            granted = hasLocation,
                            onRequest = {
                                locationLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        )

                        PermissionRow(
                            icon = Icons.Default.Layers,
                            title = "Vykreslování přes jiné aplikace",
                            subtitle = "Pro průhledné okno nad navigací či hudbou",
                            granted = hasOverlay,
                            onRequest = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                        )

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            PermissionRow(
                                icon = Icons.Default.Notifications,
                                title = "Oznámení (volitelné)",
                                subtitle = "Pro rychlé zavření z horní lišty",
                                granted = hasNotifications,
                                onRequest = {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            )
                        }
                    }
                }
            }

            SettingsCard(
                settings = settings,
                onAlphaChange = { alpha ->
                    HudSettingsStore.update(context) { it.copy(backgroundAlpha = alpha) }
                },
                onFontSizeChange = { level ->
                    HudSettingsStore.update(context) { it.copy(fontSizeLevel = level) }
                },
                onLayoutChange = { horizontal ->
                    HudSettingsStore.update(context) { it.copy(horizontalLayout = horizontal) }
                },
                onOffsetDelta = { delta ->
                    HudSettingsStore.update(context) {
                        it.copy(altitudeOffsetMeters = (it.altitudeOffsetMeters + delta).coerceIn(-200, 200))
                    }
                },
                onOffsetReset = {
                    HudSettingsStore.update(context) { it.copy(altitudeOffsetMeters = 0) }
                }
            )

            Text(
                text = "Tip: Po zapnutí přepněte na navigaci nebo přehrávač hudby. Plovoucí okno můžete prstem přesunout kamkoli na displeji a křížkem × ho kdykoli zavřít.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF94A3B8)
            )
        }
    }
}

@Composable
private fun LiveStatusCard(state: HudLiveState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (state.hasFix) "${state.speedKmh}" else "--",
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text("km/h", color = Color(0xFFCBD5E1), fontSize = 14.sp)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = state.altitudeMeters?.toString() ?: "--",
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF6EE7B7)
                    )
                    Text("m n. m.", color = Color(0xFFA7F3D0), fontSize = 14.sp)
                }
            }

            val statusText = when {
                !state.isRunning -> "Plovoucí okno je vypnuté"
                !state.hasFix -> "Hledám GPS signál…"
                else -> {
                    val sourceLabel = when (state.altitudeSource) {
                        AltitudeSource.NMEA_MSL -> "výška z NMEA (nad mořem)"
                        AltitudeSource.ANDROID_MSL -> "výška z Android MSL"
                        AltitudeSource.WGS84_ESTIMATED -> "výška z GPS (přepočet nad moře)"
                        AltitudeSource.NONE -> "výška nedostupná"
                    }
                    val acc = state.accuracyMeters?.let { " • přesnost ±${it.roundToInt()} m" } ?: ""
                    "Aktivní • $sourceLabel$acc"
                }
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF94A3B8),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else icon,
            contentDescription = null,
            tint = if (granted) Color(0xFF34D399) else Color(0xFFFBBF24)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
        }
        if (!granted) {
            FilledTonalButton(onClick = onRequest) {
                Text("Povolit")
            }
        }
    }
}

@Composable
private fun SettingsCard(
    settings: HudSettings,
    onAlphaChange: (Float) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onLayoutChange: (Boolean) -> Unit,
    onOffsetDelta: (Int) -> Unit,
    onOffsetReset: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Vzhled plovoucího okna",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Column {
                val transparencyPct = ((1f - settings.backgroundAlpha) * 100).roundToInt()
                Text("Průhlednost pozadí: $transparencyPct %")
                Slider(
                    value = settings.backgroundAlpha,
                    onValueChange = onAlphaChange,
                    valueRange = 0f..0.90f
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Velikost písma")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Malé", 1 to "Střední", 2 to "Velké").forEach { (level, label) ->
                        FilterChip(
                            selected = settings.fontSizeLevel == level,
                            onClick = { onFontSizeChange(level) },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Rozložení údajů")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.horizontalLayout,
                        onClick = { onLayoutChange(true) },
                        label = { Text("Vedle sebe") }
                    )
                    FilterChip(
                        selected = !settings.horizontalLayout,
                        onClick = { onLayoutChange(false) },
                        label = { Text("Pod sebou") }
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val offsetSign = if (settings.altitudeOffsetMeters > 0) "+" else ""
                Text("Ruční korekce výšky: $offsetSign${settings.altitudeOffsetMeters} m")
                val compactPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { onOffsetDelta(-5) }, contentPadding = compactPadding, modifier = Modifier.weight(1f)) { Text("-5") }
                    OutlinedButton(onClick = { onOffsetDelta(-1) }, contentPadding = compactPadding, modifier = Modifier.weight(1f)) { Text("-1") }
                    OutlinedButton(onClick = onOffsetReset, contentPadding = compactPadding, modifier = Modifier.weight(1f)) { Text("0") }
                    OutlinedButton(onClick = { onOffsetDelta(1) }, contentPadding = compactPadding, modifier = Modifier.weight(1f)) { Text("+1") }
                    OutlinedButton(onClick = { onOffsetDelta(5) }, contentPadding = compactPadding, modifier = Modifier.weight(1f)) { Text("+5") }
                }
            }
        }
    }
}
