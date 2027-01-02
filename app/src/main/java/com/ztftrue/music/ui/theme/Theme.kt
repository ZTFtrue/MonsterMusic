package com.ztftrue.music.ui.theme

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.media3.common.util.UnstableApi
import androidx.palette.graphics.Palette
import com.ztftrue.music.ImageSource
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.utils.CustomColorUtils
import com.ztftrue.music.utils.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * “On” colors are primarily applied to text, iconography,
 *  and strokes. Sometimes, they are applied to surfaces.
 */
private val DarkColorScheme = darkColorScheme(
    primary = md_theme_dark_primary,
    onPrimary = md_theme_dark_onPrimary,
    primaryContainer = md_theme_dark_primaryContainer,
    onPrimaryContainer = md_theme_dark_onPrimaryContainer,
    secondary = md_theme_dark_secondary,
    onSecondary = md_theme_dark_onSecondary,
    secondaryContainer = md_theme_dark_secondaryContainer,
    onSecondaryContainer = md_theme_dark_onSecondaryContainer,
    tertiary = md_theme_dark_tertiary,
    onTertiary = md_theme_dark_onTertiary,
    tertiaryContainer = md_theme_dark_tertiaryContainer,
    onTertiaryContainer = md_theme_dark_onTertiaryContainer,
    error = md_theme_dark_error,
    errorContainer = md_theme_dark_errorContainer,
    onError = md_theme_dark_onError,
    onErrorContainer = md_theme_dark_onErrorContainer,
    background = md_theme_dark_background,
    onBackground = md_theme_dark_onBackground,
    surface = md_theme_dark_surface,
    onSurface = md_theme_dark_onSurface,
    surfaceVariant = md_theme_dark_surfaceVariant,
    onSurfaceVariant = md_theme_dark_onSurfaceVariant,
    outline = md_theme_dark_outline,
    inverseOnSurface = md_theme_dark_inverseOnSurface,
    inverseSurface = md_theme_dark_inverseSurface,
    inversePrimary = md_theme_dark_inversePrimary,
    surfaceTint = md_theme_dark_surfaceTint,
    outlineVariant = md_theme_dark_outlineVariant,
    scrim = md_theme_dark_scrim,
)

private val LightColorScheme = lightColorScheme(
    primary = md_theme_light_primary,
    onPrimary = md_theme_light_onPrimary,
    primaryContainer = md_theme_light_primaryContainer,
    onPrimaryContainer = md_theme_light_onPrimaryContainer,
    secondary = md_theme_light_secondary,
    onSecondary = md_theme_light_onSecondary,
    secondaryContainer = md_theme_light_secondaryContainer,
    onSecondaryContainer = md_theme_light_onSecondaryContainer,
    tertiary = md_theme_light_tertiary,
    onTertiary = md_theme_light_onTertiary,
    tertiaryContainer = md_theme_light_tertiaryContainer,
    onTertiaryContainer = md_theme_light_onTertiaryContainer,
    error = md_theme_light_error,
    errorContainer = md_theme_light_errorContainer,
    onError = md_theme_light_onError,
    onErrorContainer = md_theme_light_onErrorContainer,
    background = md_theme_light_background,
    onBackground = md_theme_light_onBackground,
    surface = md_theme_light_surface,
    onSurface = md_theme_light_onSurface,
    surfaceVariant = md_theme_light_surfaceVariant,
    onSurfaceVariant = md_theme_light_onSurfaceVariant,
    outline = md_theme_light_outline,
    inverseOnSurface = md_theme_light_inverseOnSurface,
    inverseSurface = md_theme_light_inverseSurface,
    inversePrimary = md_theme_light_inversePrimary,
    surfaceTint = md_theme_light_surfaceTint,
    outlineVariant = md_theme_light_outlineVariant,
    scrim = md_theme_light_scrim,
)

@OptIn(UnstableApi::class)
@Composable
fun MusicPitchTheme(
    musicViewModel: MusicViewModel,
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = remember {
        mutableStateOf(LightColorScheme)
    }

    fun generateAndApplyColorScheme(
        bitmap: Bitmap,
        currentColorScheme: MutableState<ColorScheme>,
        defaultColorScheme: ColorScheme
    ) {
        Palette.from(bitmap).generate { palette ->
            if (palette == null) {
                Log.w(
                    "ColorPalette",
                    "Palette could not be generated from bitmap. Using default ColorScheme."
                )
                currentColorScheme.value = defaultColorScheme
                return@generate
            }

            val dominantColor =
                palette.dominantSwatch?.rgb ?: defaultColorScheme.background.toArgb()
            val isBgDark = ColorUtils.calculateLuminance(dominantColor) < 0.35

            fun ensureTextContrast(bgArgb: Int, preferredArgb: Int? = null): Color {
                val lightText = 0xFFF3F6F8.toInt()
                val darkText = 0xFF14181B.toInt()
                if (preferredArgb != null && preferredArgb != 0) {
                    val opaquePreferred = ColorUtils.setAlphaComponent(preferredArgb, 255)
                    if (ColorUtils.calculateContrast(opaquePreferred, bgArgb) >= 4.5) {
                        return Color(opaquePreferred)
                    }
                }
                val lightContrast = ColorUtils.calculateContrast(lightText, bgArgb)
                val darkContrast = ColorUtils.calculateContrast(darkText, bgArgb)
                return Color(if (lightContrast >= darkContrast) lightText else darkText)
            }

            fun ensureAccentContrast(accentArgb: Int, bgArgb: Int): Int {
                val opaque = ColorUtils.setAlphaComponent(accentArgb, 255)
                if (ColorUtils.calculateContrast(opaque, bgArgb) >= 3.0) {
                    return opaque
                }
                val target = if (isBgDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
                var blended = opaque
                for (step in 1..6) {
                    blended = ColorUtils.blendARGB(opaque, target, step * 0.14f)
                    if (ColorUtils.calculateContrast(blended, bgArgb) >= 3.0) {
                        return blended
                    }
                }
                return blended
            }

            val rawPrimary = palette.vibrantSwatch?.rgb
                ?: palette.lightMutedSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: defaultColorScheme.primary.toArgb()
            val primaryColor = ensureAccentContrast(rawPrimary, dominantColor)

            val rawSecondary = palette.darkVibrantSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: palette.vibrantSwatch?.rgb
                ?: primaryColor
            val secondaryColor = ensureAccentContrast(rawSecondary, dominantColor)

            val surfaceArgb = ColorUtils.blendARGB(
                dominantColor,
                if (isBgDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
                0.07f
            )
            val surfaceVariantArgb = ColorUtils.blendARGB(
                dominantColor,
                if (isBgDark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
                0.14f
            )
            val primaryContainerArgb = ColorUtils.blendARGB(primaryColor, dominantColor, 0.55f)
            val secondaryContainerArgb = ColorUtils.blendARGB(secondaryColor, dominantColor, 0.55f)
            val tertiaryArgb = ensureAccentContrast(
                palette.vibrantSwatch?.rgb ?: defaultColorScheme.tertiary.toArgb(),
                dominantColor
            )
            val onBgColor = ensureTextContrast(dominantColor, palette.dominantSwatch?.bodyTextColor)

            currentColorScheme.value = currentColorScheme.value.copy(
                background = Color(dominantColor),
                surface = Color(surfaceArgb),
                onBackground = onBgColor,
                onSurface = ensureTextContrast(surfaceArgb, palette.dominantSwatch?.bodyTextColor),
                primary = Color(primaryColor),
                onPrimary = ensureTextContrast(primaryColor),
                primaryContainer = Color(primaryContainerArgb),
                onPrimaryContainer = ensureTextContrast(primaryContainerArgb),
                secondary = Color(secondaryColor),
                onSecondary = ensureTextContrast(secondaryColor),
                secondaryContainer = Color(secondaryContainerArgb),
                onSecondaryContainer = ensureTextContrast(secondaryContainerArgb),
                surfaceVariant = Color(surfaceVariantArgb),
                onSurfaceVariant = ensureTextContrast(surfaceVariantArgb).copy(alpha = 0.85f),
                tertiary = Color(tertiaryArgb),
                onTertiary = ensureTextContrast(tertiaryArgb),
                outline = onBgColor.copy(alpha = 0.45f),
                outlineVariant = onBgColor.copy(alpha = 0.20f),
                surfaceTint = Color(primaryColor),
                error = defaultColorScheme.error,
                onError = defaultColorScheme.onError,
                scrim = defaultColorScheme.scrim,
            )
        }
    }


    LaunchedEffect(
        musicViewModel.themeSelected.intValue,
        musicViewModel.needRefreshTheme.value
    ) {
        // "Follow System", "Light", "Dark", "Follow Music Cover","material you"
        if (musicViewModel.themeSelected.intValue == 0) {
            colorScheme.value = if (darkTheme) DarkColorScheme else LightColorScheme
        } else if (musicViewModel.themeSelected.intValue == 1) {
            colorScheme.value = LightColorScheme
        } else if (musicViewModel.themeSelected.intValue == 2) {
            colorScheme.value = DarkColorScheme
        } else if (musicViewModel.themeSelected.intValue == 3) {
            when (val cover = musicViewModel.currentMusicCover.value) {
                is ImageSource.Resource -> {
                    if (cover.id == R.drawable.songs_thumbnail_cover) {
                        colorScheme.value = if (darkTheme) DarkColorScheme else LightColorScheme
                    } else {
                        val bitmap = withContext(Dispatchers.IO) {
                            Utils.decodeSampledBitmapFromResource(context.applicationContext.resources, cover.id, 256, 256)
                                ?: BitmapFactory.decodeResource(context.applicationContext.resources, cover.id)
                        }
                        if (bitmap != null) {
                            generateAndApplyColorScheme(
                                bitmap,
                                colorScheme,
                                if (darkTheme) DarkColorScheme else LightColorScheme
                            )
                        }
                    }
                }

                is ImageSource.BitmapFile -> {
                    generateAndApplyColorScheme(
                        cover.bitmap,
                        colorScheme,
                        if (darkTheme) DarkColorScheme else LightColorScheme
                    )
                }

                is ImageSource.FilePath -> {
                    withContext(Dispatchers.IO) {
                        val bitmap = Utils.decodeSampledBitmapFromFile(cover.path, 256, 256)
                            ?: BitmapFactory.decodeFile(cover.path)
                        if (bitmap != null) {
                            withContext(Dispatchers.Main) {
                                generateAndApplyColorScheme(
                                    bitmap,
                                    colorScheme,
                                    if (darkTheme) DarkColorScheme else LightColorScheme
                                )
                            }
                        }
                    }
                }
            }
        } else if (musicViewModel.themeSelected.intValue == 4) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                colorScheme.value =
                    if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(
                        context
                    )
            }
        }
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val darkColor = !CustomColorUtils.isColorDark(colorScheme.value.background.toArgb())
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = darkColor
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars =
                darkColor
        }
    }

    MaterialTheme(
        colorScheme = colorScheme.value,
        typography = Typography,
        content = {
            CompositionLocalProvider(LocalContentColor provides colorScheme.value.onBackground) {
                content()
            }
        }
    )
}

