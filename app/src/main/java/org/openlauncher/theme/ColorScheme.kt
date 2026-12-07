package org.openlauncher.theme

/**
 * Material 3 colour roles for one brightness. Role → tone mapping follows the Material 3 spec, so
 * every on-colour has at least 4.5:1 contrast against its container (see ColorSchemeTest).
 */
data class ColorScheme(
    val isDark: Boolean,
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val inversePrimary: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    val tertiary: Int,
    val onTertiary: Int,
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceDim: Int,
    val surfaceBright: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val outline: Int,
    val outlineVariant: Int,
    /** The palettes the roles came from, for contrast fallbacks against custom colours. */
    val palettes: CorePalette,
) {
    companion object {
        fun from(p: CorePalette, dark: Boolean): ColorScheme {
            val n = p.neutral
            val nv = p.neutralVariant
            fun accent(t: TonalPalette) = if (dark) intArrayOf(t.tone(80), t.tone(20), t.tone(30), t.tone(90))
            else intArrayOf(t.tone(40), t.tone(100), t.tone(90), t.tone(10))
            val pr = accent(p.primary)
            val se = accent(p.secondary)
            val te = accent(p.tertiary)
            val er = accent(p.error)
            return if (dark) ColorScheme(
                isDark = true,
                primary = pr[0], onPrimary = pr[1], primaryContainer = pr[2], onPrimaryContainer = pr[3],
                inversePrimary = p.primary.tone(40),
                secondary = se[0], onSecondary = se[1], secondaryContainer = se[2], onSecondaryContainer = se[3],
                tertiary = te[0], onTertiary = te[1], tertiaryContainer = te[2], onTertiaryContainer = te[3],
                error = er[0], onError = er[1], errorContainer = er[2], onErrorContainer = er[3],
                background = n.tone(6), onBackground = n.tone(90),
                surface = n.tone(6), onSurface = n.tone(90),
                surfaceVariant = nv.tone(30), onSurfaceVariant = nv.tone(80),
                surfaceDim = n.tone(6), surfaceBright = n.tone(24),
                surfaceContainerLowest = n.tone(4), surfaceContainerLow = n.tone(10), surfaceContainer = n.tone(12),
                surfaceContainerHigh = n.tone(17), surfaceContainerHighest = n.tone(22),
                inverseSurface = n.tone(90), inverseOnSurface = n.tone(20),
                outline = nv.tone(60), outlineVariant = nv.tone(30),
                palettes = p,
            ) else ColorScheme(
                isDark = false,
                primary = pr[0], onPrimary = pr[1], primaryContainer = pr[2], onPrimaryContainer = pr[3],
                inversePrimary = p.primary.tone(80),
                secondary = se[0], onSecondary = se[1], secondaryContainer = se[2], onSecondaryContainer = se[3],
                tertiary = te[0], onTertiary = te[1], tertiaryContainer = te[2], onTertiaryContainer = te[3],
                error = er[0], onError = er[1], errorContainer = er[2], onErrorContainer = er[3],
                background = n.tone(98), onBackground = n.tone(10),
                surface = n.tone(98), onSurface = n.tone(10),
                surfaceVariant = nv.tone(90), onSurfaceVariant = nv.tone(30),
                surfaceDim = n.tone(87), surfaceBright = n.tone(98),
                surfaceContainerLowest = n.tone(100), surfaceContainerLow = n.tone(96), surfaceContainer = n.tone(94),
                surfaceContainerHigh = n.tone(92), surfaceContainerHighest = n.tone(90),
                inverseSurface = n.tone(20), inverseOnSurface = n.tone(95),
                outline = nv.tone(50), outlineVariant = nv.tone(80),
                palettes = p,
            )
        }
    }
}
