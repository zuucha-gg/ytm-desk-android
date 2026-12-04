package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.ytmdesk.android.DeskOptions
import java.io.File
import kotlin.math.abs

internal enum class DeskTheme(
    val id: String,
    val title: String,
    base: Long,
    surface: Long,
    primary: Long,
    val look: ThemeLook = ThemeLook.Gradient,
    val group: ThemeGroup = ThemeGroup.Featured,
    tint: Long = surface,
    val haloX: Float = .82f,
) {
    Default("default", "默认", 0xFF080808, 0xFF121212, 0xFF1ED760),
    PureBlack("pure-black", "Pure Black · 纯黑", 0xFF000000, 0xFF0A0A0C, 0xFFA3EFD8, ThemeLook.Minimal),
    SpotifyLight("spotify-light", "Spotify · 浅色", 0xFFFAFAFA, 0xFFF0F0F0, 0xFF146C36, ThemeLook.Light),
    Hdr("hdr", "HDR", 0xFF080911, 0xFF242345, 0xFFDCE7FF, ThemeLook.Hdr, tint = 0xFF363468),
    Aurora("aurora", "极光", 0xFF111A33, 0xFF19544E, 0xFFB3FFE6, tint = 0xFF28386A, haloX = .22f),
    Sunset("sunset", "暮色", 0xFF301C32, 0xFF713B52, 0xFFFFD3AE, tint = 0xFFA75856),
    Midnight("midnight", "午夜蓝", 0xFF11172B, 0xFF263C72, 0xFFC9DBFF),
    BetterYtm("better-ytm", "Better-YTM", 0xFF09090C, 0xFF25232C, 0xFFF7EFFF, ThemeLook.Artwork),
    Apple("apple-music", "Apple Music", 0xFFF5F5F7, 0xFFFDFCFD, 0xFFC9143B, ThemeLook.Light, tint = 0xFFF4D8E0),
    Spotlight("spotlight", "Spotlight", 0xFF101016, 0xFF31283B, 0xFFFFF4D7, ThemeLook.Spotlight, haloX = .50f),
    Minimal("minimal", "Minimal", 0xFF111114, 0xFF212126, 0xFFF2F2F5, ThemeLook.Minimal),
    Dynamic("dynamic-background", "Dynamic Background", 0xFF102124, 0xFF24464A, 0xFFCEFFF2, ThemeLook.Motion),
    Lucid("lucid", "Lucid", 0xFF151C2D, 0xFF363455, 0xFFE9E2FF, ThemeLook.Glass, tint = 0xFF556088),
    LiquidGlassDark("liquid-glass-dark", "液态玻璃 · 深色", 0xFF0C1524, 0xFF192840, 0xFFA2CAFF, ThemeLook.Glass, tint = 0xFF526BA8, haloX = .24f),
    LiquidGlassLight("liquid-glass-light", "液态玻璃 · 浅色", 0xFFDCE8F6, 0xFFF3F8FF, 0xFF2456A8, ThemeLook.Glass, tint = 0xFFD3BCF3, haloX = .78f),
    EvenBetter("even-better", "Even Better Lyrics Plus", 0xFF271827, 0xFF53394B, 0xFFFFE6CB, ThemeLook.Motion, tint = 0xFF754857),
    Neon("neon", "Neon Arcade", 0xFF130C23, 0xFF372157, 0xFFFF9CEC, group = ThemeGroup.Desk, tint = 0xFF102D39),
    Jade("jade", "Jade Garden", 0xFF101E19, 0xFF263E30, 0xFFD4E7AB, group = ThemeGroup.Desk, tint = 0xFF344E36, haloX = .18f),
    Amber("amber", "Amber Vinyl", 0xFF211611, 0xFF422A1C, 0xFFFFC285, group = ThemeGroup.Desk, tint = 0xFF563323),
    Glacier("glacier", "冰川", 0xFF0D1A24, 0xFF254151, 0xFFB5EDFF, group = ThemeGroup.Desk, tint = 0xFF3A697E, haloX = .22f),
    Sakura("sakura-ink", "樱墨", 0xFF251521, 0xFF51334A, 0xFFFFC7E1, group = ThemeGroup.Desk, tint = 0xFF71374E),
    DeepOcean("deep-ocean", "深海", 0xFF0A2027, 0xFF16464B, 0xFF9DF5DD, group = ThemeGroup.Desk, tint = 0xFF27645D, haloX = .52f),
    VinylStudio("studio", "黑胶工作室", 0xFF1B1B1D, 0xFF363438, 0xFFF2E9D7, group = ThemeGroup.Desk),
    Moonstone("moonstone", "月光石", 0xFF171729, 0xFF383D5D, 0xFFD2D5FF, group = ThemeGroup.Desk, tint = 0xFF646E9D, haloX = .22f),
    Terracotta("terracotta", "赤陶", 0xFF2C1918, 0xFF573529, 0xFFFFB9A1, group = ThemeGroup.Desk, tint = 0xFF975039),
    Blackberry("blackberry", "黑莓", 0xFF1B1229, 0xFF4C2C50, 0xFFF5BEE8, group = ThemeGroup.Desk, tint = 0xFF75446F),
    Mint("mint-glass", "薄荷玻璃", 0xFF102521, 0xFF245249, 0xFFBCF9D8, ThemeLook.Glass, ThemeGroup.Desk, tint = 0xFF49856E, haloX = .14f),
    Terminal("terminal", "Green Terminal", 0xFF090F0B, 0xFF18251C, 0xFF9EF7A6, ThemeLook.Terminal, ThemeGroup.Desk),
    Studio("mobile-studio", "录音室", 0xFF101412, 0xFF245B46, 0xFF65E7A0, group = ThemeGroup.Phone),
    Rose("mobile-rose", "玫瑰", 0xFF211421, 0xFF903A65, 0xFFFF9EBE, group = ThemeGroup.Phone),
    Ocean("mobile-ocean", "深海 · 手机", 0xFF071C24, 0xFF14747F, 0xFF80EDE4, group = ThemeGroup.Phone),
    Violet("mobile-violet", "夜紫", 0xFF171226, 0xFF643EB0, 0xFFD2B4FF, group = ThemeGroup.Phone),
    Moss("mobile-moss", "苔绿", 0xFF161C13, 0xFF577037, 0xFFC4E085, group = ThemeGroup.Phone),
    Vinyl("mobile-vinyl", "黑胶", 0xFF15100F, 0xFF773A2C, 0xFFF5AA72, group = ThemeGroup.Phone),
    Cobalt("mobile-cobalt", "钴蓝", 0xFF101426, 0xFF315BAC, 0xFFC0D5FF, group = ThemeGroup.Phone),
    MaterialYou("material-you", "Material You 动态莫奈", 0xFF121318, 0xFF1E222B, 0xFFA8C7FA, ThemeLook.Gradient, ThemeGroup.Phone),
    Catppuccin("catppuccin-mocha", "Catppuccin Mocha", 0xFF1E1E2E, 0xFF313244, 0xFFCBA6F7, ThemeLook.Gradient, ThemeGroup.Phone, tint = 0xFF45475A),
    Caffeine("caffeine", "Caffeine 醇咖", 0xFF120D0A, 0xFF281D16, 0xFFD99B66, ThemeLook.Minimal, ThemeGroup.Phone, tint = 0xFF3A291E),
    Amoled("amoled-black", "AMOLED 纯黑省电", 0xFF000000, 0xFF0E0E10, 0xFF1ED760, ThemeLook.Minimal, ThemeGroup.Phone, tint = 0xFF09090B);

    val accent = Color(primary)
    val background = Color(base)
    val panel = Color(surface)
    val glow = Color(tint)
    val light = look == ThemeLook.Light || id == "liquid-glass-light"
    val text = if (light) Color(0xFF211F24) else Color(0xFFF7F5FC)
    val accentInk = if (light) Color.White else background
    val coverAlpha = when (look) {
        ThemeLook.Artwork -> .26f
        ThemeLook.Motion -> .54f
        ThemeLook.Glass -> if (id == "liquid-glass-light") .36f else .48f
        else -> 0f
    }

    fun isLight(options: DeskOptions): Boolean = when (options.appearanceMode) {
        "light" -> true
        "dark" -> false
        else -> light
    }

    fun colors(options: DeskOptions = DeskOptions(), coverAccent: Color? = null, context: Context? = null): androidx.compose.material3.ColorScheme {
        val useLight = isLight(options)
        if (this == MaterialYou && context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val baseScheme = if (useLight) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
            val customAccent = when {
                options.accentOverrideHex.isNotBlank() -> runCatching { Color(android.graphics.Color.parseColor(options.accentOverrideHex)) }.getOrNull()
                options.artworkAccent && coverAccent != null -> coverAccent
                else -> null
            }
            return if (customAccent != null) baseScheme.copy(primary = customAccent, secondary = lerp(customAccent, baseScheme.onSurface, .25f)) else baseScheme
        }
        val effectiveBg = when {
            useLight == light -> background
            useLight -> Color(0xFFF5F5F7)
            else -> Color(0xFF0E0F14)
        }
        val effectivePanel = when {
            useLight == light -> panel
            useLight -> Color(0xFFFDFCFD)
            else -> Color(0xFF1A1C24)
        }
        val effectiveText = if (useLight) Color(0xFF211F24) else Color(0xFFF7F5FC)
        val effectiveAccent = when {
            options.accentOverrideHex.isNotBlank() -> runCatching {
                Color(android.graphics.Color.parseColor(options.accentOverrideHex))
            }.getOrDefault(accent)
            options.artworkAccent && coverAccent != null -> coverAccent
            else -> accent
        }
        val effectiveInk = if (useLight) Color.White else effectiveBg
        val isGlass = look == ThemeLook.Glass
        val glassSurface = if (isGlass) {
            if (useLight) Color.White.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.11f)
        } else effectivePanel
        val glassSurfaceVariant = if (isGlass) {
            if (useLight) Color.White.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.08f)
        } else if (useLight) Color(0xFFF0EDF2) else lerp(effectivePanel, effectiveBg, .26f)
        val glassSecondaryContainer = if (isGlass) {
            if (useLight) Color.White.copy(alpha = 0.64f)
            else Color.White.copy(alpha = 0.18f)
        } else lerp(effectivePanel, effectiveAccent, .13f)
        val glassOutlineVariant = if (isGlass) {
            if (useLight) Color.White.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.34f)
        } else lerp(effectivePanel, effectiveText, .20f)
        return (if (useLight) lightColorScheme() else darkColorScheme()).copy(
            primary = effectiveAccent, onPrimary = effectiveInk,
            primaryContainer = if (isGlass) glassSecondaryContainer else if (useLight) lerp(Color.White, effectiveAccent, .15f) else lerp(effectiveBg, effectivePanel, .78f),
            onPrimaryContainer = effectiveText,
            secondary = if (useLight) lerp(effectiveAccent, Color.Black, .18f) else lerp(effectiveAccent, Color.White, .32f),
            secondaryContainer = glassSecondaryContainer, onSecondaryContainer = effectiveText,
            background = effectiveBg, onBackground = effectiveText, surface = glassSurface, onSurface = effectiveText,
            surfaceVariant = glassSurfaceVariant,
            onSurfaceVariant = if (useLight) Color(0xFF3E4250) else lerp(effectiveAccent, Color(0xFFE8ECF7), .78f),
            outline = if (isGlass) Color.White.copy(alpha = if (useLight) 0.65f else 0.34f) else lerp(effectivePanel, effectiveText, .37f),
            outlineVariant = glassOutlineVariant,
        )
    }

    companion object {
        fun fromPreference(value: String?) = entries.firstOrNull { it.id == value || it.name == value } ?: Default
    }
}

internal val DeskPresetFonts = listOf(
    "system" to "系统默认",
    "sans" to "清晰无衬线",
    "serif" to "典雅衬线",
    "rounded" to "柔和手写圆",
    "condensed" to "紧凑窄体",
    "mono" to "等宽字体",
    "cursive" to "艺术斜体",
)

internal fun resolvePresetTypeface(presetFont: String): Typeface? = when (presetFont) {
    "sans" -> Typeface.SANS_SERIF
    "serif" -> Typeface.SERIF
    "rounded" -> runCatching { Typeface.create("casual", Typeface.NORMAL) }.getOrNull() ?: Typeface.SANS_SERIF
    "condensed" -> runCatching { Typeface.create("sans-serif-condensed", Typeface.NORMAL) }.getOrNull() ?: Typeface.SANS_SERIF
    "mono" -> Typeface.MONOSPACE
    "cursive" -> runCatching { Typeface.create("cursive", Typeface.NORMAL) }.getOrNull() ?: Typeface.SERIF
    else -> null
}

internal fun resolvePresetFontFamily(presetFont: String): FontFamily? = when (presetFont) {
    "sans" -> FontFamily.SansSerif
    "serif" -> FontFamily.Serif
    "rounded" -> runCatching { FontFamily(Typeface.create("casual", Typeface.NORMAL)) }.getOrNull() ?: FontFamily.SansSerif
    "condensed" -> runCatching { FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL)) }.getOrNull() ?: FontFamily.SansSerif
    "mono" -> FontFamily.Monospace
    "cursive" -> FontFamily.Cursive
    else -> null
}

@Composable
internal fun rememberDeskTypography(options: DeskOptions): Typography {
    return remember(options.presetFont, options.customBodyFontPath, options.customHeadingFontPath) {
        fun loadFamily(path: String): FontFamily? {
            if (path.isBlank()) return null
            val file = File(path)
            if (!file.exists() || file.length() <= 0L) return null
            return runCatching { FontFamily(Typeface.createFromFile(file)) }.getOrNull()
        }
        val base = Typography()
        val preset = resolvePresetFontFamily(options.presetFont)
        val body = loadFamily(options.customBodyFontPath) ?: preset
        val heading = loadFamily(options.customHeadingFontPath) ?: body
        if (body == null && heading == null) return@remember base
        base.copy(
            displayLarge = base.displayLarge.copy(fontFamily = heading ?: base.displayLarge.fontFamily),
            displayMedium = base.displayMedium.copy(fontFamily = heading ?: base.displayMedium.fontFamily),
            displaySmall = base.displaySmall.copy(fontFamily = heading ?: base.displaySmall.fontFamily),
            headlineLarge = base.headlineLarge.copy(fontFamily = heading ?: base.headlineLarge.fontFamily),
            headlineMedium = base.headlineMedium.copy(fontFamily = heading ?: base.headlineMedium.fontFamily),
            headlineSmall = base.headlineSmall.copy(fontFamily = heading ?: base.headlineSmall.fontFamily),
            titleLarge = base.titleLarge.copy(fontFamily = heading ?: base.titleLarge.fontFamily),
            titleMedium = base.titleMedium.copy(fontFamily = heading ?: base.titleMedium.fontFamily),
            titleSmall = base.titleSmall.copy(fontFamily = body ?: base.titleSmall.fontFamily),
            bodyLarge = base.bodyLarge.copy(fontFamily = body ?: base.bodyLarge.fontFamily),
            bodyMedium = base.bodyMedium.copy(fontFamily = body ?: base.bodyMedium.fontFamily),
            bodySmall = base.bodySmall.copy(fontFamily = body ?: base.bodySmall.fontFamily),
            labelLarge = base.labelLarge.copy(fontFamily = body ?: base.labelLarge.fontFamily),
            labelMedium = base.labelMedium.copy(fontFamily = body ?: base.labelMedium.fontFamily),
            labelSmall = base.labelSmall.copy(fontFamily = body ?: base.labelSmall.fontFamily),
        )
    }
}

internal enum class ThemeGroup(val title: String) { Featured("电脑精选"), Desk("YTM Desk"), Phone("手机主题") }
internal enum class ThemeLook { Gradient, Hdr, Artwork, Light, Spotlight, Minimal, Motion, Glass, Terminal }

internal fun Modifier.deskGradient(theme: DeskTheme) = drawWithCache {
    val radius = if (theme.look == ThemeLook.Spotlight) .50f else .78f
    val glow = Brush.radialGradient(
        listOf(theme.glow, theme.glow.copy(alpha = .35f), Color.Transparent),
        center = Offset(size.width * theme.haloX, size.height * .09f), radius = (size.maxDimension * radius).coerceAtLeast(1f))
    val glassOrb2 = if (theme.look == ThemeLook.Glass) Brush.radialGradient(
        listOf(theme.accent.copy(alpha = if (theme.light) .26f else .34f), Color.Transparent),
        center = Offset(size.width * (1f - theme.haloX), size.height * .84f),
        radius = (size.maxDimension * .72f).coerceAtLeast(1f),
    ) else null
    val glassSheen = if (theme.look == ThemeLook.Glass) Brush.linearGradient(
        listOf(Color.White.copy(alpha = if (theme.light) .34f else .09f), Color.Transparent, Color.White.copy(alpha = if (theme.light) .18f else .04f)),
        start = Offset(0f, 0f),
        end = Offset(size.width, size.height),
    ) else null
    val shade = Brush.linearGradient(listOf(theme.background, theme.panel, theme.background),
        start = Offset(size.width, 0f), end = Offset(0f, size.height))
    val scanlines = if (theme.look == ThemeLook.Terminal) Path().apply {
        val step = 4.dp.toPx()
        var y = step
        while (y < size.height) { moveTo(0f, y); lineTo(size.width, y); y += step }
    } else null
    onDrawBehind {
        if (theme.look == ThemeLook.Minimal) drawRect(theme.background)
        else {
            drawRect(shade)
            drawRect(glow, alpha = if (theme.look == ThemeLook.Hdr) .83f else if (theme.look == ThemeLook.Glass) .82f else .62f)
            if (glassOrb2 != null) drawRect(glassOrb2)
            if (glassSheen != null) drawRect(glassSheen)
        }
        if (scanlines != null) drawPath(scanlines, theme.accent.copy(alpha = .075f), style = Stroke(1.dp.toPx()))
    }
}

@Composable
internal fun rememberCoverAccentColor(artwork: String?, enabled: Boolean): Color? {
    val context = LocalContext.current
    var accent by remember(artwork, enabled) { mutableStateOf<Color?>(null) }
    androidx.compose.runtime.LaunchedEffect(artwork, enabled) {
        if (!enabled || artwork.isNullOrBlank()) {
            accent = null
            return@LaunchedEffect
        }
        accent = withContext(Dispatchers.IO) {
            runCatching {
                val loader = ImageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(artwork)
                    .size(48)
                    .allowHardware(false)
                    .build()
                val res = loader.execute(req) as? SuccessResult ?: return@runCatching null
                val bmp = res.image.toBitmap()
                val hsv = FloatArray(3)
                var bestColor: Int? = null
                var bestScore = -1f
                val stepX = (bmp.width / 16).coerceAtLeast(1)
                val stepY = (bmp.height / 16).coerceAtLeast(1)
                var y = 0
                while (y < bmp.height) {
                    var x = 0
                    while (x < bmp.width) {
                        val px = bmp.getPixel(x, y)
                        if (android.graphics.Color.alpha(px) >= 180) {
                            android.graphics.Color.colorToHSV(px, hsv)
                            if (hsv[1] >= 0.22f && hsv[2] >= 0.25f) {
                                val score = hsv[1] * 0.7f + (1f - abs(hsv[2] - 0.68f)) * 0.3f
                                if (score > bestScore) {
                                    bestScore = score
                                    bestColor = px
                                }
                            }
                        }
                        x += stepX
                    }
                    y += stepY
                }
                bestColor?.let { raw ->
                    android.graphics.Color.colorToHSV(raw, hsv)
                    hsv[1] = hsv[1].coerceIn(0.35f, 0.85f)
                    hsv[2] = hsv[2].coerceIn(0.55f, 0.92f)
                    Color(android.graphics.Color.HSVToColor(hsv))
                }
            }.getOrNull()
        }
    }
    return accent
}

@Composable
private fun CrossfadeBackdropImage(
    artwork: String?,
    sizePx: Int,
    modifier: Modifier,
    alpha: Float,
) {
    val context = LocalContext.current
    val target = artwork.orEmpty()
    var baseArt by remember { mutableStateOf(target) }
    var incomingArt by remember { mutableStateOf<String?>(null) }
    var incomingLoaded by remember { mutableStateOf(false) }
    val incomingAlpha = remember { Animatable(0f) }

    LaunchedEffect(target) {
        if (target.isBlank()) return@LaunchedEffect
        if (baseArt.isBlank()) {
            baseArt = target
            incomingArt = null
            incomingLoaded = false
            incomingAlpha.snapTo(0f)
        } else if (target != baseArt && target != incomingArt) {
            incomingLoaded = false
            incomingAlpha.snapTo(0f)
            incomingArt = target
        }
    }

    LaunchedEffect(incomingArt, incomingLoaded) {
        val next = incomingArt ?: return@LaunchedEffect
        if (!incomingLoaded) return@LaunchedEffect
        incomingAlpha.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
        baseArt = next
        incomingArt = null
        incomingLoaded = false
        incomingAlpha.snapTo(0f)
    }

    Box(modifier) {
        if (baseArt.isNotBlank()) {
            val baseReq = remember(baseArt, sizePx, context) {
                ImageRequest.Builder(context).data(baseArt).size(sizePx).build()
            }
            AsyncImage(
                model = baseReq,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = alpha,
            )
        }
        val next = incomingArt
        if (!next.isNullOrBlank()) {
            val nextReq = remember(next, sizePx, context) {
                ImageRequest.Builder(context).data(next).size(sizePx).build()
            }
            AsyncImage(
                model = nextReq,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = alpha * incomingAlpha.value,
                onSuccess = { incomingLoaded = true },
            )
        }
    }
}

@Composable
internal fun DeskBackdrop(
    theme: DeskTheme,
    artwork: String?,
    moving: Boolean,
    coverBackdropMode: String = "theme",
    modifier: Modifier = Modifier,
    ambientGlow: Boolean = true,
    performanceMode: Boolean = false,
) {
    val coverAlpha = if (performanceMode) 0f else when (coverBackdropMode) {
        "off" -> 0f
        "on" -> theme.coverAlpha.coerceAtLeast(.34f)
        else -> theme.coverAlpha
    }
    val scrimBg by animateColorAsState(
        targetValue = theme.background,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "backdrop_scrim_bg",
    )
    Box(modifier.deskGradient(theme)) {
        if (!performanceMode && ambientGlow) {
            val breathe = if (moving && ValueAnimator.areAnimatorsEnabled())
                rememberInfiniteTransition(label = "ambilight").animateFloat(
                    initialValue = 0.34f, targetValue = 0.50f,
                    animationSpec = infiniteRepeatable(tween(7000), RepeatMode.Reverse), label = "ambilight alpha"
                ) else null
            CrossfadeBackdropImage(
                artwork = artwork,
                sizePx = 160,
                modifier = Modifier.matchParentSize().graphicsLayer {
                    scaleX = 1.18f
                    scaleY = 1.18f
                }.blur(56.dp),
                alpha = breathe?.value ?: 0.38f,
            )
        }
        if (coverAlpha > 0f) {
            val animation = if (theme.look == ThemeLook.Motion && moving && ValueAnimator.areAnimatorsEnabled())
                rememberInfiniteTransition(label = "cover background").animateFloat(
                    initialValue = -1f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(22000), RepeatMode.Reverse), label = "cover drift"
                ) else null
            CrossfadeBackdropImage(
                artwork = artwork,
                sizePx = 224,
                modifier = Modifier.matchParentSize().graphicsLayer {
                    if (theme.look == ThemeLook.Motion) {
                        scaleX = 1.16f
                        scaleY = 1.16f
                        translationX = (animation?.value ?: 0f) * size.width * .06f
                    }
                }.blur(if (theme.look == ThemeLook.Motion) 34.dp else 48.dp),
                alpha = coverAlpha,
            )
        }
        val isGlass = theme.look == ThemeLook.Glass
        val hasArt = !performanceMode && ambientGlow && !artwork.isNullOrBlank()
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            scrimBg.copy(alpha = if (isGlass) .08f else if (hasArt) .16f else .12f),
            scrimBg.copy(alpha = if (isGlass) .28f else if (hasArt) .48f else .56f),
            scrimBg.copy(alpha = if (isGlass) .60f else if (hasArt) .86f else 1f)
        ))))
    }
}

@Composable
internal fun ThemeGallery(selected: DeskTheme, choose: (DeskTheme) -> Unit) {
    var group by rememberSaveable { mutableStateOf(selected.group.name) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for (choice in ThemeGroup.entries)
                FilterChip(choice.name == group, onClick = { group = choice.name }, label = { Text(choice.title, maxLines = 1) })
        }
        for (pair in DeskTheme.entries.filter { it.group.name == group }.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (theme in pair) {
                    val active = selected == theme
                    val shape = RoundedCornerShape(16.dp)
                    Column(Modifier.weight(1f).clip(shape).background(theme.panel)
                        .border(if (active) 2.dp else 1.dp, theme.accent.copy(alpha = if (active) 1f else .20f), shape)
                        .selectable(active, role = Role.RadioButton, onClick = { choose(theme) })
                        .padding(9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1.8f).clip(RoundedCornerShape(10.dp)).deskGradient(theme)) {
                            Column(Modifier.align(Alignment.CenterStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.width(32.dp).height(4.dp).background(theme.accent, CircleShape))
                                Box(Modifier.width(23.dp).height(3.dp).background(theme.text.copy(alpha = .45f), CircleShape))
                            }
                            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(26.dp).background(theme.accent, CircleShape),
                                contentAlignment = Alignment.Center) {
                                PlayerIcon(if (active) Glyph.Check else Glyph.Play, null, theme.accentInk, 15)
                            }
                        }
                        Text(theme.title, color = theme.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 3.dp, start = 3.dp))
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
