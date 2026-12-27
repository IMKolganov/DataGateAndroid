package com.imkolganov.datagate.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import java.util.Calendar

/** True in December, January and February. [month] is a [Calendar.MONTH] value. */
fun isNewYearSeason(month: Int = Calendar.getInstance().get(Calendar.MONTH)): Boolean =
    month == Calendar.DECEMBER || month == Calendar.JANUARY || month == Calendar.FEBRUARY

/** User opt-out for the seasonal look; on by default. */
object NewYearThemePreferenceStore {
    private const val PREFS_NAME = "datagate_ui"
    private const val KEY_ENABLED = "new_year_theme"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }
}

/*
 * Fir green stays primary so that "connect" actions never read as errors;
 * holiday red is secondary and gold is tertiary.
 */
internal val NewYearLightColorScheme = LightColorScheme.copy(
    primary = Color(0xFF12683F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFBDEFD0),
    onPrimaryContainer = Color(0xFF002111),
    inversePrimary = Color(0xFF8AD7AC),
    secondary = Color(0xFFB3262E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDAD8),
    onSecondaryContainer = Color(0xFF410007),
    tertiary = Color(0xFF7A5900),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDF9E),
    onTertiaryContainer = Color(0xFF261A00),
    background = Color(0xFFF4F9FB),
    surface = Color(0xFFF8FCFD),
    surfaceVariant = Color(0xFFDCE8E4),
    onSurfaceVariant = Color(0xFF3F4945),
    outline = Color(0xFF6F7975),
    outlineVariant = Color(0xFFBFC9C4),
    surfaceDim = Color(0xFFE4EEF0),
    surfaceBright = Color(0xFFFBFEFF),
    surfaceContainerLowest = Color(0xFFE2ECEF),
    surfaceContainerLow = Color(0xFFEBF3F5),
    surfaceContainer = Color(0xFFEEF5F7),
    surfaceContainerHigh = Color(0xFFF3F8FA),
    surfaceContainerHighest = Color(0xFFF7FBFC),
)

internal val NewYearDarkColorScheme = DarkColorScheme.copy(
    primary = Color(0xFF8AD7AC),
    onPrimary = Color(0xFF003920),
    primaryContainer = Color(0xFF00522F),
    onPrimaryContainer = Color(0xFFBDEFD0),
    inversePrimary = Color(0xFF12683F),
    secondary = Color(0xFFFFB3B1),
    onSecondary = Color(0xFF680012),
    secondaryContainer = Color(0xFF8F0A1C),
    onSecondaryContainer = Color(0xFFFFDAD8),
    tertiary = Color(0xFFF5C04A),
    onTertiary = Color(0xFF402D00),
    tertiaryContainer = Color(0xFF5C4300),
    onTertiaryContainer = Color(0xFFFFDF9E),
    background = Color(0xFF0B1424),
    surface = Color(0xFF0B1424),
    surfaceVariant = Color(0xFF36465C),
    onSurfaceVariant = Color(0xFFC3CEDF),
    outline = Color(0xFF8D98AA),
    outlineVariant = Color(0xFF3B475A),
    surfaceDim = Color(0xFF060C17),
    surfaceBright = Color(0xFF19253A),
    surfaceContainerLowest = Color(0xFF050A13),
    surfaceContainerLow = Color(0xFF101A2C),
    surfaceContainer = Color(0xFF141F32),
    surfaceContainerHigh = Color(0xFF1A263B),
    surfaceContainerHighest = Color(0xFF212E45),
)
