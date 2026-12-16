package cz.pavel.gpshud

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HudSettings(
    val backgroundAlpha: Float = 0.55f,
    val fontSizeLevel: Int = 1, // 0 = small, 1 = medium, 2 = large
    val horizontalLayout: Boolean = true,
    val altitudeOffsetMeters: Int = 0,
    val overlayX: Int = 24,
    val overlayY: Int = 120
)

object HudSettingsStore {
    private const val PREFS_NAME = "gps_hud_prefs"
    private const val KEY_ALPHA = "bg_alpha"
    private const val KEY_FONT_LEVEL = "font_level"
    private const val KEY_HORIZONTAL = "horizontal"
    private const val KEY_ALT_OFFSET = "alt_offset"
    private const val KEY_X = "overlay_x"
    private const val KEY_Y = "overlay_y"

    private val _settings = MutableStateFlow(HudSettings())
    val settings: StateFlow<HudSettings> = _settings.asStateFlow()

    private var loaded = false

    fun load(context: Context): HudSettings {
        if (loaded) return _settings.value
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val restored = HudSettings(
            backgroundAlpha = prefs.getFloat(KEY_ALPHA, 0.55f).coerceIn(0f, 0.90f),
            fontSizeLevel = prefs.getInt(KEY_FONT_LEVEL, 1).coerceIn(0, 2),
            horizontalLayout = prefs.getBoolean(KEY_HORIZONTAL, true),
            altitudeOffsetMeters = prefs.getInt(KEY_ALT_OFFSET, 0).coerceIn(-200, 200),
            overlayX = prefs.getInt(KEY_X, 24),
            overlayY = prefs.getInt(KEY_Y, 120)
        )
        _settings.value = restored
        loaded = true
        return restored
    }

    fun update(context: Context, transform: (HudSettings) -> HudSettings) {
        val current = load(context)
        val updated = transform(current)
        _settings.value = updated
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_ALPHA, updated.backgroundAlpha)
            .putInt(KEY_FONT_LEVEL, updated.fontSizeLevel)
            .putBoolean(KEY_HORIZONTAL, updated.horizontalLayout)
            .putInt(KEY_ALT_OFFSET, updated.altitudeOffsetMeters)
            .putInt(KEY_X, updated.overlayX)
            .putInt(KEY_Y, updated.overlayY)
            .apply()
    }
}
