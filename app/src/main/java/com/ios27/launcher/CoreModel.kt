package com.ios27.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.Calendar
import android.graphics.Color as AndroidColor

data class AppEntry(
    val label: String,
    val packageName: String,
    val activityName: String
)

object Prefs {
    private const val NAME = "ios27_launcher_prefs_v3"
    private fun sp(c: Context) = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getString(c: Context, k: String, d: String): String = sp(c).getString(k, d) ?: d
    fun putString(c: Context, k: String, v: String) { sp(c).edit().putString(k, v).apply() }

    fun getInt(c: Context, k: String, d: Int): Int = sp(c).getInt(k, d)
    fun putInt(c: Context, k: String, v: Int) { sp(c).edit().putInt(k, v).apply() }

    fun getFloat(c: Context, k: String, d: Float): Float = sp(c).getFloat(k, d)
    fun putFloat(c: Context, k: String, v: Float) { sp(c).edit().putFloat(k, v).apply() }

    fun getBool(c: Context, k: String, d: Boolean): Boolean = sp(c).getBoolean(k, d)
    fun putBool(c: Context, k: String, v: Boolean) { sp(c).edit().putBoolean(k, v).apply() }

    fun getStringSet(c: Context, k: String, def: Set<String> = emptySet()): Set<String> =
        sp(c).getStringSet(k, def) ?: def

    fun putStringSet(c: Context, k: String, v: Set<String>) {
        sp(c).edit().putStringSet(k, v).apply()
    }
}

object AppScanner {
    fun scan(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list: List<ResolveInfo> = pm.queryIntentActivities(intent, 0)
        return list.map {
            AppEntry(
                label = it.loadLabel(pm).toString(),
                packageName = it.activityInfo.packageName,
                activityName = it.activityInfo.name
            )
        }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    fun launch(context: Context, app: AppEntry) {
        try {
            val i = Intent().apply {
                setClassName(app.packageName, app.activityName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            context.startActivity(i)
        } catch (_: Exception) {
            try {
                context.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(it)
                }
            } catch (_: Exception) {}
        }
    }

    fun openAppInfo(context: Context, pkg: String) {
        try {
            val i = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            i.data = Uri.parse("package:$pkg")
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        } catch (_: Exception) {}
    }

    fun uninstall(context: Context, pkg: String) {
        try {
            val i = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(i)
        } catch (_: Exception) {}
    }
}

data class IconPackInfo(val label: String, val packageName: String)

object IconPackManager {
    fun listInstalledIconPacks(context: Context): List<IconPackInfo> {
        val pm = context.packageManager
        val out = LinkedHashMap<String, IconPackInfo>()
        val actions = listOf(
            "org.adw.launcher.THEMES",
            "com.gau.go.launcherex.theme",
            "com.novalauncher.THEME"
        )
        for (act in actions) {
            try {
                val intents = pm.queryIntentActivities(Intent(act), 0)
                for (ri in intents) {
                    val pkg = ri.activityInfo.packageName
                    if (pkg != context.packageName) {
                        out[pkg] = IconPackInfo(ri.loadLabel(pm).toString(), pkg)
                    }
                }
            } catch (_: Exception) {}
        }
        return out.values.toList()
    }

    private val filterCache = HashMap<String, Map<String, String>>()

    private fun loadAppFilter(context: Context, packPkg: String): Map<String, String> {
        filterCache[packPkg]?.let { return it }
        val map = HashMap<String, String>()
        try {
            val packCtx = context.createPackageContext(packPkg, Context.CONTEXT_IGNORE_SECURITY)
            val res = packCtx.resources
            val xmlId = res.getIdentifier("appfilter", "xml", packPkg)
            if (xmlId != 0) {
                val parser = res.getXml(xmlId)
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name.equals("item", true)) {
                        var comp: String? = null
                        var drawableName: String? = null
                        for (i in 0 until parser.attributeCount) {
                            val an = parser.getAttributeName(i).lowercase()
                            val av = parser.getAttributeValue(i)
                            if (an.endsWith("component")) comp = av
                            if (an.endsWith("drawable")) drawableName = av
                        }
                        if (!comp.isNullOrBlank() && !drawableName.isNullOrBlank()) {
                            val pkg = extractPackageFromComponent(comp)
                            if (!pkg.isNullOrBlank()) map[pkg] = drawableName
                        }
                    }
                    event = parser.next()
                }
            }
        } catch (_: Exception) {}
        filterCache[packPkg] = map
        return map
    }

    private fun extractPackageFromComponent(comp: String): String? {
        val start = comp.indexOf('{')
        val slash = comp.indexOf('/', if (start >= 0) start else 0)
        return if (start >= 0 && slash > start) {
            comp.substring(start + 1, slash).trim()
        } else null
    }

    fun loadPackDrawable(context: Context, packPkg: String, app: AppEntry): android.graphics.drawable.Drawable? {
        return try {
            val packCtx = context.createPackageContext(packPkg, Context.CONTEXT_IGNORE_SECURITY)
            val res = packCtx.resources
            val filter = loadAppFilter(context, packPkg)
            val mapped = filter[app.packageName]
            var id = 0
            if (!mapped.isNullOrBlank()) {
                id = res.getIdentifier(mapped, "drawable", packPkg)
            }
            if (id == 0) {
                val candidates = listOf(
                    app.packageName.replace('.', '_'),
                    app.packageName.substringAfterLast('.'),
                    app.label.lowercase().replace(" ", "_"),
                    app.label.lowercase().replace(" ", "")
                )
                for (cand in candidates) {
                    val candidateId = res.getIdentifier(cand, "drawable", packPkg)
                    if (candidateId != 0) { id = candidateId; break }
                }
            }
            if (id != 0) {
                if (android.os.Build.VERSION.SDK_INT >= 21) res.getDrawable(id, packCtx.theme)
                else @Suppress("DEPRECATION") res.getDrawable(id)
            } else null
        } catch (_: Exception) { null }
    }
}

object IconEngine {
    private val cache = LruCache<String, ImageBitmap>(220)

    fun clearCache() = cache.evictAll()

    fun customIconFile(context: Context, pkg: String): File {
        val dir = File(context.filesDir, "custom_icons")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${pkg.replace('.', '_')}.png")
    }

    fun saveCustomIcon(context: Context, pkg: String, bitmap: Bitmap) {
        try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 160, 160, true)
            customIconFile(context, pkg).outputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            clearCache()
        } catch (_: Exception) {}
    }

    private fun isAppleStyleTarget(app: AppEntry): Boolean {
        val s = (app.packageName + " " + app.label).lowercase()
        return s.contains("dialer") || s.contains("phone") || s.contains("telepon") ||
            s.contains("mms") || s.contains("sms") || s.contains("message") || s.contains("pesan") ||
            s.contains("camera") || s.contains("kamera") ||
            s.contains("gallery") || s.contains("photos") || s.contains("galeri") ||
            s.contains("settings") || s.contains("pengaturan") ||
            s.contains("clock") || s.contains("deskclock") || s.contains("jam") ||
            s.contains("calendar") || s.contains("kalender") ||
            s.contains("calculator") || s.contains("kalkulator") ||
            s.contains("note") || s.contains("catatan") ||
            s.contains("documentsui") || s.contains("files") || s.contains("berkas") ||
            s.contains("weather") || s.contains("cuaca") ||
            s.contains("mail") || s.contains("email") ||
            s.contains("contacts") || s.contains("kontak") ||
            s.contains("safari") || (app.packageName.contains("browser") && !s.contains("chrome")) ||
            (s.contains("music") && !s.contains("spotify")) ||
            (s.contains("store") && !s.contains("play"))
    }

    fun loadIcon(
        context: Context,
        app: AppEntry,
        iconStyle: String,
        packPkg: String,
        sizePx: Int = 160
    ): ImageBitmap {
        val key = "${app.packageName}|$iconStyle|$packPkg|$sizePx|${customIconFile(context, app.packageName).lastModified()}"
        cache.get(key)?.let { return it }

        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // 1. Custom gallery icon
        val custom = customIconFile(context, app.packageName)
        if (custom.exists()) {
            val decoded = try { BitmapFactory.decodeFile(custom.absolutePath) } catch (_: Exception) { null }
            if (decoded != null) {
                drawSquircleBitmap(canvas, decoded, sizePx)
                val ib = bmp.asImageBitmap()
                cache.put(key, ib)
                return ib
            }
        }

        // 2. Icon Pack APK
        if (iconStyle == "ICON_PACK" && packPkg.isNotBlank() && packPkg != "default") {
            val packDrawable = IconPackManager.loadPackDrawable(context, packPkg, app)
            if (packDrawable != null) {
                val temp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val c2 = Canvas(temp)
                packDrawable.setBounds(0, 0, sizePx, sizePx)
                packDrawable.draw(c2)
                drawSquircleBitmap(canvas, temp, sizePx)
                val ib = bmp.asImageBitmap()
                cache.put(key, ib)
                return ib
            }
        }

        // 3. Original squircle (real app icon in iOS squircle)
        if (iconStyle == "ORIGINAL_SQUIRCLE") {
            try {
                val d = context.packageManager.getApplicationIcon(app.packageName)
                val temp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val c2 = Canvas(temp)
                d.setBounds(0, 0, sizePx, sizePx)
                d.draw(c2)
                drawSquircleBitmap(canvas, temp, sizePx)
                val ib = bmp.asImageBitmap()
                cache.put(key, ib)
                return ib
            } catch (_: Exception) {}
        }

        // 4. SMART iOS 27: Apple-style vector for system apps, real icon squircle for 3rd party
        if (iconStyle == "IOS27_SMART") {
            if (!isAppleStyleTarget(app)) {
                try {
                    val d = context.packageManager.getApplicationIcon(app.packageName)
                    val temp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                    val c2 = Canvas(temp)
                    d.setBounds(0, 0, sizePx, sizePx)
                    d.draw(c2)
                    drawSquircleBitmap(canvas, temp, sizePx)
                    val ib = bmp.asImageBitmap()
                    cache.put(key, ib)
                    return ib
                } catch (_: Exception) {}
            }
        }

        // 5. Vector Apple/iOS 27 Liquid Glass icon
        drawAppleVectorIcon(canvas, app, sizePx.toFloat())

        val ib = bmp.asImageBitmap()
        cache.put(key, ib)
        return ib
    }

    private fun drawAppleVectorIcon(canvas: Canvas, app: AppEntry, size: Float) {
        val pad = size * 0.035f
        val inner = size - pad * 2
        val path = buildSquirclePath(inner)

        // Drop shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
            maskFilter = android.graphics.BlurMaskFilter(size * 0.035f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.save()
        canvas.translate(pad, pad + size * 0.015f)
        canvas.drawPath(path, shadowPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(pad, pad)
        canvas.clipPath(path)

        val s = (app.packageName + " " + app.label).lowercase()

        // Background gradient per Apple app
        val (c1, c2) = appleColors(s)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, inner,
                intArrayOf(c1, c2), null,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, inner, inner, bg)

        // Specific detailed Apple icon artwork
        when {
            s.contains("photos") || s.contains("gallery") || s.contains("galeri") -> drawPhotosPetals(canvas, inner)
            s.contains("clock") || s.contains("deskclock") || s.contains("jam") -> drawClockFace(canvas, inner)
            s.contains("calendar") || s.contains("kalender") -> drawCalendarIcon(canvas, inner)
            s.contains("camera") || s.contains("kamera") -> drawCameraIcon(canvas, inner)
            s.contains("safari") || s.contains("browser") -> drawSafariCompass(canvas, inner)
            s.contains("settings") || s.contains("pengaturan") -> drawSettingsGears(canvas, inner)
            s.contains("calculator") || s.contains("kalkulator") -> drawCalcIcon(canvas, inner)
            s.contains("note") || s.contains("catatan") -> drawNotesIcon(canvas, inner)
            s.contains("weather") || s.contains("cuaca") -> drawWeatherIcon(canvas, inner)
            s.contains("files") || s.contains("berkas") || s.contains("documents") -> drawFilesFolder(canvas, inner)
            s.contains("store") -> drawAppStoreIcon(canvas, inner)
            s.contains("mail") -> drawMailIcon(canvas, inner)
            s.contains("music") -> drawMusicIcon(canvas, inner)
            s.contains("phone") || s.contains("dialer") || s.contains("telepon") -> drawPhoneHandset(canvas, inner)
            s.contains("message") || s.contains("sms") || s.contains("mms") || s.contains("pesan") -> drawMessageBubble(canvas, inner)
            s.contains("contact") || s.contains("kontak") -> drawContactsIcon(canvas, inner)
            else -> drawGenericAppleGlyph(canvas, inner, app.label)
        }

        // Top glass sheen + bottom reflection
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, inner * 0.55f,
                intArrayOf(0x50FFFFFF, 0x00FFFFFF), null,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, inner, inner * 0.55f, sheen)

        val bottomGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, inner * 0.65f, 0f, inner,
                intArrayOf(0x00FFFFFF, 0x22000000), null,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, inner * 0.65f, inner, inner, bottomGlow)

        canvas.restore()

        // Crisp inner glass border
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = inner * 0.018f
            color = 0x44FFFFFF
        }
        canvas.save()
        canvas.translate(pad, pad)
        canvas.drawPath(path, border)
        canvas.restore()
    }

    private fun appleColors(s: String): Pair<Int, Int> {
        return when {
            s.contains("phone") || s.contains("dialer") || s.contains("telepon") ->
                0xFF65E86B.toInt() to 0xFF27C93F.toInt()
            s.contains("message") || s.contains("sms") || s.contains("mms") || s.contains("pesan") ->
                0xFF67F075.toInt() to 0xFF1FC843.toInt()
            s.contains("safari") || s.contains("browser") ->
                0xFF36B7FF.toInt() to 0xFF007AFF.toInt()
            s.contains("camera") || s.contains("kamera") ->
                0xFF8E8E93.toInt() to 0xFF3A3A3C.toInt()
            s.contains("photos") || s.contains("gallery") || s.contains("galeri") ->
                0xFFFFFFFF.toInt() to 0xFFF2F2F7.toInt()
            s.contains("clock") || s.contains("deskclock") || s.contains("jam") ->
                0xFF2C2C2E.toInt() to 0xFF000000.toInt()
            s.contains("calendar") || s.contains("kalender") ->
                0xFFFFFFFF.toInt() to 0xFFF2F2F7.toInt()
            s.contains("settings") || s.contains("pengaturan") ->
                0xFFB0B0B5.toInt() to 0xFF636366.toInt()
            s.contains("calculator") || s.contains("kalkulator") ->
                0xFF3A3A3C.toInt() to 0xFF1C1C1E.toInt()
            s.contains("note") || s.contains("catatan") ->
                0xFFFFF6D6.toInt() to 0xFFFFD84D.toInt()
            s.contains("weather") || s.contains("cuaca") ->
                0xFF4FC3F7.toInt() to 0xFF1565C0.toInt()
            s.contains("files") || s.contains("berkas") || s.contains("documents") ->
                0xFF64D2FF.toInt() to 0xFF0A84FF.toInt()
            s.contains("store") ->
                0xFF45B8FF.toInt() to 0xFF0A6CFF.toInt()
            s.contains("mail") ->
                0xFF5AC8FA.toInt() to 0xFF0066E6.toInt()
            s.contains("music") ->
                0xFFFF5E7E.toInt() to 0xFFFA233B.toInt()
            s.contains("contact") || s.contains("kontak") ->
                0xFFD1D1D6.toInt() to 0xFF8E8E93.toInt()
            else -> 0xFF5AC8FA.toInt() to 0xFF007AFF.toInt()
        }
    }

    private fun drawPhoneHandset(c: Canvas, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            this.style = Paint.Style.FILL
        }
        val path = Path().apply {
            val cx = s / 2f
            val cy = s / 2f
            moveTo(cx - s * 0.24f, cy - s * 0.25f)
            cubicTo(cx - s * 0.15f, cy - s * 0.12f, cx - s * 0.05f, cy + s * 0.02f, cx + s * 0.12f, cy + s * 0.20f)
            lineTo(cx + s * 0.23f, cy + s * 0.09f)
            cubicTo(cx + s * 0.26f, cy + s * 0.06f, cx + s * 0.31f, cy + s * 0.07f, cx + s * 0.33f, cy + s * 0.11f)
            lineTo(cx + s * 0.38f, cy + s * 0.24f)
            cubicTo(cx + s * 0.39f, cy + s * 0.28f, cx + s * 0.37f, cy + s * 0.32f, cx + s * 0.34f, cy + s * 0.34f)
            cubicTo(cx + s * 0.12f, cy + s * 0.44f, cx - s * 0.14f, cy + s * 0.16f, cx - s * 0.36f, cy - s * 0.12f)
            cubicTo(cx - s * 0.38f, cy - s * 0.16f, cx - s * 0.37f, cy - s * 0.21f, cx - s * 0.33f, cy - s * 0.24f)
            lineTo(cx - s * 0.20f, cy - s * 0.33f)
            cubicTo(cx - s * 0.16f, cy - s * 0.35f, cx - s * 0.11f, cy - s * 0.34f, cx - s * 0.08f, cy - s * 0.30f)
            close()
        }
        c.drawPath(path, p)
    }

    private fun drawMessageBubble(c: Canvas, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val cx = s / 2f
        val cy = s / 2f
        val r = s * 0.27f
        c.drawOval(RectF(cx - r, cy - r * 0.92f, cx + r, cy + r * 0.78f), p)
        val tail = Path().apply {
            moveTo(cx - r * 0.55f, cy + r * 0.45f)
            cubicTo(cx - r * 0.65f, cy + r * 0.85f, cx - r * 0.95f, cy + r * 0.95f, cx - r * 0.85f, cy + r * 1.05f)
            cubicTo(cx - r * 0.55f, cy + r * 0.95f, cx - r * 0.30f, cy + r * 0.75f, cx - r * 0.18f, cy + r * 0.62f)
            close()
        }
        c.drawPath(tail, p)
    }

    private fun drawCameraIcon(c: Canvas, s: Float) {
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5E5EA.toInt() }
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2C2C2E.toInt() }
        val lensRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = s * 0.045f
            color = 0xFF1C1C1E.toInt()
        }
        val cx = s / 2f
        val cy = s / 2f + s * 0.03f
        val r = s * 0.25f
        // Body trapezoid rounded
        val rect = RectF(s * 0.16f, s * 0.26f, s * 0.84f, s * 0.76f)
        c.drawRoundRect(rect, s * 0.08f, s * 0.08f, body)
        // Top viewfinder bump
        c.drawRoundRect(RectF(s * 0.33f, s * 0.18f, s * 0.52f, s * 0.30f), s * 0.03f, s * 0.03f, body)
        // Flash dot
        c.drawCircle(s * 0.73f, s * 0.34f, s * 0.022f, dark)
        // Lens
        c.drawCircle(cx, cy, r, dark)
        c.drawCircle(cx, cy, r * 0.78f, lensRing)
        c.drawCircle(cx, cy, r * 0.55f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3C.toInt() })
        c.drawCircle(cx - r * 0.15f, cy - r * 0.15f, r * 0.18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt() })
    }

    private fun drawPhotosPetals(c: Canvas, s: Float) {
        val cx = s / 2f
        val cy = s / 2f
        val colors = listOf(
            0xFFFFCC00.toInt(), 0xFFFF9500.toInt(), 0xFFFF3B30.toInt(),
            0xFFAF52DE.toInt(), 0xFF007AFF.toInt(), 0xFF34C759.toInt(),
            0xFFFF2D55.toInt(), 0xFF5856D6.toInt()
        )
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = s * 0.24f
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45 - 90).toDouble())
            val px = cx + kotlin.math.cos(angle).toFloat() * r
            val py = cy + kotlin.math.sin(angle).toFloat() * r
            p.color = colors[i]
            p.alpha = 215
            c.drawCircle(px, py, r * 0.56f, p)
        }
        p.color = 0x55FFFFFF
        c.drawCircle(cx, cy, s * 0.10f, p)
    }

    private fun drawClockFace(c: Canvas, s: Float) {
        val cx = s / 2f
        val cy = s / 2f
        val r = s * 0.40f
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = s * 0.028f
            color = 0xFFFFFFFF.toInt()
            strokeCap = Paint.Cap.ROUND
        }
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C1C1E.toInt() })
        c.drawCircle(cx, cy, r, stroke)
        for (i in 0 until 12) {
            val a = Math.toRadians((i * 30 - 90).toDouble())
            val r1 = if (i % 3 == 0) r * 0.78f else r * 0.86f
            val x1 = cx + kotlin.math.cos(a).toFloat() * r1
            val y1 = cy + kotlin.math.sin(a).toFloat() * r1
            val x2 = cx + kotlin.math.cos(a).toFloat() * r * 0.93f
            val y2 = cy + kotlin.math.sin(a).toFloat() * r * 0.93f
            c.drawLine(x1, y1, x2, y2, stroke)
        }
        // Hands 10:10
        val hourA = Math.toRadians(-60.0)
        val minA = Math.toRadians(60.0)
        c.drawLine(cx, cy, cx + kotlin.math.cos(hourA).toFloat() * r * 0.48f, cy + kotlin.math.sin(hourA).toFloat() * r * 0.48f, stroke)
        c.drawLine(cx, cy, cx + kotlin.math.cos(minA).toFloat() * r * 0.72f, cy + kotlin.math.sin(minA).toFloat() * r * 0.72f, stroke)
        c.drawCircle(cx, cy, s * 0.035f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF9F0A.toInt() })
    }

    private fun drawCalendarIcon(c: Canvas, s: Float) {
        val cal = Calendar.getInstance()
        val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFA233B.toInt() }
        c.drawRect(0f, 0f, s, s * 0.30f, red)
        val days = arrayOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")
        val dayName = days[cal.get(Calendar.DAY_OF_WEEK) - 1]
        val dayNum = cal.get(Calendar.DAY_OF_MONTH).toString()
        val tpDay = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = s * 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        c.drawText(dayName, s / 2f, s * 0.21f, tpDay)
        val tpNum = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1C1C1E.toInt()
            textSize = s * 0.44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        c.drawText(dayNum, s / 2f, s * 0.74f, tpNum)
    }

    private fun drawSafariCompass(c: Canvas, s: Float) {
        val cx = s / 2f
        val cy = s / 2f
        val r = s * 0.40f
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = s * 0.03f
            color = 0xCCFFFFFF.toInt()
        }
        c.drawCircle(cx, cy, r, ring)
        for (i in 0 until 36) {
            val a = Math.toRadians((i * 10 - 90).toDouble())
            val len = if (i % 9 == 0) r * 0.16f else r * 0.08f
            val x1 = cx + kotlin.math.cos(a).toFloat() * (r - len)
            val y1 = cy + kotlin.math.sin(a).toFloat() * (r - len)
            val x2 = cx + kotlin.math.cos(a).toFloat() * r
            val y2 = cy + kotlin.math.sin(a).toFloat() * r
            c.drawLine(x1, y1, x2, y2, ring)
        }
        // Needle
        val needle = Path().apply {
            moveTo(cx, cy - r * 0.68f)
            lineTo(cx + r * 0.16f, cy)
            lineTo(cx, cy + r * 0.68f)
            lineTo(cx - r * 0.16f, cy)
            close()
        }
        val redNeedle = Path().apply {
            moveTo(cx, cy - r * 0.68f)
            lineTo(cx + r * 0.16f, cy)
            lineTo(cx, cy)
            close()
        }
        c.drawPath(needle, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
        c.drawPath(redNeedle, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt() })
    }

    private fun drawSettingsGears(c: Canvas, s: Float) {
        val cx = s / 2f
        val cy = s / 2f
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3C.toInt() }
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5E5EA.toInt() }
        // Outer gear
        val rOuter = s * 0.36f
        for (i in 0 until 12) {
            val a = Math.toRadians((i * 30).toDouble())
            val x = cx + kotlin.math.cos(a).toFloat() * rOuter * 0.88f
            val y = cy + kotlin.math.sin(a).toFloat() * rOuter * 0.88f
            c.drawCircle(x, y, s * 0.055f, dark)
        }
        c.drawCircle(cx, cy, rOuter * 0.86f, dark)
        c.drawCircle(cx, cy, rOuter * 0.62f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8E8E93.toInt() })
        c.drawCircle(cx, cy, rOuter * 0.42f, white)
        c.drawCircle(cx, cy, rOuter * 0.22f, dark)
        // Small inner gear
        c.drawCircle(cx, cy, rOuter * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB0B0B5.toInt() })
    }

    private fun drawCalcIcon(c: Canvas, s: Float) {
        val cx = s / 2f
        val cy = s / 2f
        val orange = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF9F0A.toInt() }
        val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD1D1D6.toInt() }
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF636366.toInt() }
        c.drawRoundRect(RectF(s * 0.22f, s * 0.22f, s * 0.78f, s * 0.78f), s * 0.08f, s * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2C2C2E.toInt() })
        // Display
        c.drawRoundRect(RectF(s * 0.28f, s * 0.27f, s * 0.72f, s * 0.38f), s * 0.02f, s * 0.02f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C1C1E.toInt() })
        // Grid buttons
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                val x = s * 0.31f + col * s * 0.115f
                val y = s * 0.44f + row * s * 0.105f
                val p = when (col) { 0 -> light; 1 -> dark; else -> orange }
                c.drawCircle(x, y, s * 0.038f, p)
            }
        }
        // Zero bar
        c.drawRoundRect(RectF(s * 0.28f, s * 0.72f, s * 0.50f, s * 0.76f), s * 0.02f, s * 0.02f, light)
        c.drawCircle(s * 0.65f, s * 0.74f, s * 0.038f, orange)
    }

    private fun drawNotesIcon(c: Canvas, s: Float) {
        // Yellow header + white paper
        c.drawRect(0f, 0f, s, s * 0.28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD60A.toInt() })
        c.drawRect(0f, s * 0.28f, s, s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFBEB.toInt() })
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD1D1D6.toInt()
            strokeWidth = s * 0.025f
        }
        for (i in 0 until 3) {
            val y = s * 0.44f + i * s * 0.15f
            c.drawLine(s * 0.14f, y, s * 0.86f, y, line)
        }
    }

    private fun drawWeatherIcon(c: Canvas, s: Float) {
        val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD60A.toInt() }
        val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        c.drawCircle(s * 0.38f, s * 0.38f, s * 0.16f, sun)
        c.drawCircle(s * 0.56f, s * 0.54f, s * 0.18f, cloud)
        c.drawCircle(s * 0.36f, s * 0.58f, s * 0.15f, cloud)
        c.drawRoundRect(RectF(s * 0.22f, s * 0.50f, s * 0.78f, s * 0.74f), s * 0.12f, s * 0.12f, cloud)
    }

    private fun drawFilesFolder(c: Canvas, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val path = Path().apply {
            moveTo(s * 0.18f, s * 0.28f)
            lineTo(s * 0.44f, s * 0.28f)
            lineTo(s * 0.52f, s * 0.36f)
            lineTo(s * 0.82f, s * 0.36f)
            lineTo(s * 0.82f, s * 0.74f)
            lineTo(s * 0.18f, s * 0.74f)
            close()
        }
        c.drawPath(path, p)
        c.drawRect(s * 0.18f, s * 0.42f, s * 0.82f, s * 0.74f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD8F1FF.toInt() })
    }

    private fun drawAppStoreIcon(c: Canvas, s: Float) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = s * 0.065f
            color = 0xFFFFFFFF.toInt()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        // Simple 'A'
        c.drawLine(s * 0.32f, s * 0.70f, s * 0.50f, s * 0.28f, stroke)
        c.drawLine(s * 0.50f, s * 0.28f, s * 0.68f, s * 0.70f, stroke)
        c.drawLine(s * 0.38f, s * 0.56f, s * 0.62f, s * 0.56f, stroke)
    }

    private fun drawMailIcon(c: Canvas, s: Float) {
        val rect = RectF(s * 0.18f, s * 0.28f, s * 0.82f, s * 0.72f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        c.drawRoundRect(rect, s * 0.05f, s * 0.05f, p)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = s * 0.03f
            color = 0xFF0A84FF.toInt()
        }
        val flap = Path().apply {
            moveTo(s * 0.20f, s * 0.32f)
            lineTo(s * 0.50f, s * 0.54f)
            lineTo(s * 0.80f, s * 0.32f)
        }
        c.drawPath(flap, line)
    }

    private fun drawMusicIcon(c: Canvas, s: Float) {
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = s * 0.065f
            color = 0xFFFFFFFF.toInt()
            strokeCap = Paint.Cap.ROUND
        }
        c.drawCircle(s * 0.38f, s * 0.66f, s * 0.10f, white)
        c.drawCircle(s * 0.66f, s * 0.58f, s * 0.10f, white)
        c.drawLine(s * 0.48f, s * 0.64f, s * 0.48f, s * 0.30f, stroke)
        c.drawLine(s * 0.76f, s * 0.56f, s * 0.76f, s * 0.22f, stroke)
        c.drawLine(s * 0.48f, s * 0.30f, s * 0.76f, s * 0.22f, stroke)
    }

    private fun drawContactsIcon(c: Canvas, s: Float) {
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3C.toInt() }
        val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8E8E93.toInt() }
        c.drawRoundRect(RectF(s * 0.28f, s * 0.16f, s * 0.76f, s * 0.84f), s * 0.08f, s * 0.08f, body)
        c.drawCircle(s * 0.52f, s * 0.40f, s * 0.12f, head)
        c.drawOval(RectF(s * 0.34f, s * 0.54f, s * 0.70f, s * 0.84f), head)
    }

    private fun drawGenericAppleGlyph(c: Canvas, s: Float, label: String) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = s * 0.42f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val letter = label.trim().take(1).uppercase().ifBlank { "A" }
        val fm = tp.fontMetrics
        val baseline = s / 2f - (fm.ascent + fm.descent) / 2f
        c.drawText(letter, s / 2f, baseline, tp)
    }

    private fun drawSquircleBitmap(canvas: Canvas, src: Bitmap, sizePx: Int) {
        val pad = sizePx * 0.035f
        val innerSize = (sizePx - pad * 2).toInt()
        val scaled = Bitmap.createScaledBitmap(src, innerSize, innerSize, true)
        val path = buildSquirclePath(innerSize.toFloat())

        // Shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
            maskFilter = android.graphics.BlurMaskFilter(sizePx * 0.035f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.save()
        canvas.translate(pad, pad + sizePx * 0.015f)
        canvas.drawPath(path, shadowPaint)
        canvas.restore()

        canvas.save()
        canvas.translate(pad, pad)
        canvas.clipPath(path)
        canvas.drawBitmap(scaled, 0f, 0f, null)

        // Glossy top + bottom depth
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, innerSize * 0.55f,
            intArrayOf(0x38FFFFFF, 0x00FFFFFF), null,
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, innerSize.toFloat(), innerSize.toFloat(), p)

        val b = Paint(Paint.ANTI_ALIAS_FLAG)
        b.shader = android.graphics.LinearGradient(
            0f, innerSize * 0.65f, 0f, innerSize.toFloat(),
            intArrayOf(0x00000000, 0x26000000), null,
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, innerSize.toFloat(), innerSize.toFloat(), b)
        canvas.restore()

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = innerSize * 0.018f
            color = 0x44FFFFFF
        }
        canvas.save()
        canvas.translate(pad, pad)
        canvas.drawPath(path, border)
        canvas.restore()
    }

    private fun buildSquirclePath(size: Float): Path {
        val r = size * 0.235f
        val path = Path()
        path.moveTo(r, 0f)
        path.lineTo(size - r, 0f)
        path.cubicTo(size - r * 0.38f, 0f, size, r * 0.38f, size, r)
        path.lineTo(size, size - r)
        path.cubicTo(size, size - r * 0.38f, size - r * 0.38f, size, size - r, size)
        path.lineTo(r, size)
        path.cubicTo(r * 0.38f, size, 0f, size - r * 0.38f, 0f, size - r)
        path.lineTo(0f, r)
        path.cubicTo(0f, r * 0.38f, r * 0.38f, 0f, r, 0f)
        path.close()
        return path
    }
}

object WallpaperEngine {
    val titles = listOf(
        "iOS 27 Liquid Aurora",
        "iOS 27 Titanium Dark",
        "iOS 27 Ocean Glass",
        "iOS 27 Sunset Bloom",
        "iOS 27 Graphite Minimal",
        "iOS 27 Violet Nebula",
        "iOS 27 Saturn Space",
        "iOS 27 Dynamic Live Glass"
    )

    fun drawGradient(canvas: Canvas, w: Float, h: Float, id: Int, phase: Float = 0f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (id % 8) {
            0 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF061134.toInt(), 0xFF123B8A.toInt(), 0xFF3AA6FF.toInt(), 0xFFA66BFF.toInt()),
                    floatArrayOf(0f, 0.35f, 0.72f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * (0.76f + 0.03f * kotlin.math.sin(phase)), h * 0.20f, w * 0.48f, 0x66FFFFFF)
                drawGlassBlob(canvas, w * 0.18f, h * (0.74f + 0.03f * kotlin.math.cos(phase)), w * 0.58f, 0x5564D2FF)
            }
            1 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(0xFF08080A.toInt(), 0xFF1C1C1E.toInt(), 0xFF323236.toInt()),
                    null, android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.5f, h * 0.30f, w * 0.65f, 0x26FFFFFF)
            }
            2 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF011627.toInt(), 0xFF065A82.toInt(), 0xFF0A84FF.toInt(), 0xFF64D2FF.toInt()),
                    floatArrayOf(0f, 0.4f, 0.75f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.70f, h * 0.25f, w * 0.50f, 0x44FFFFFF)
            }
            3 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF190B2E.toInt(), 0xFF6A2C8B.toInt(), 0xFFFF6B6B.toInt(), 0xFFFFD166.toInt()),
                    floatArrayOf(0f, 0.38f, 0.75f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.25f, h * 0.25f, w * 0.44f, 0x44FFD166)
            }
            4 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(0xFF101012.toInt(), 0xFF222326.toInt(), 0xFF3F4046.toInt()),
                    null, android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.5f, h * 0.55f, w * 0.6f, 0x22FFFFFF)
            }
            5 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF0D0221.toInt(), 0xFF3A0CA3.toInt(), 0xFF7209B7.toInt(), 0xFF4CC9F0.toInt()),
                    floatArrayOf(0f, 0.35f, 0.7f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.7f, h * 0.2f, w * 0.5f, 0x44FFFFFF)
            }
            6 -> {
                // Saturn Space (like user screenshot)
                canvas.drawColor(0xFF040407.toInt())
                val cx = w * 0.5f
                val cy = h * 0.38f
                val r = w * 0.20f
                // Planet body
                val planetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = android.graphics.RadialGradient(
                        cx - r * 0.35f, cy - r * 0.35f, r * 1.6f,
                        intArrayOf(0xFFE5E7EB.toInt(), 0xFF9CA3AF.toInt(), 0xFF374151.toInt(), 0xFF030712.toInt()),
                        floatArrayOf(0f, 0.45f, 0.82f, 1f),
                        android.graphics.Shader.TileMode.CLAMP
                    )
                }
                canvas.drawCircle(cx, cy, r, planetPaint)
                // Rings back
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = r * 0.18f
                    color = 0xFFD1D5DB.toInt()
                    alpha = 170
                }
                val oval = RectF(cx - r * 2.15f, cy - r * 0.48f, cx + r * 2.15f, cy + r * 0.48f)
                canvas.save()
                canvas.rotate(-16f, cx, cy)
                canvas.drawOval(oval, ringPaint)
                // Front half of ring
                canvas.restore()
                val ringFront = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = r * 0.16f
                    color = 0xFFE5E7EB.toInt()
                    alpha = 220
                }
                val clipPath = Path().apply {
                    addRect(cx - r * 3f, cy, cx + r * 3f, cy + r * 2f, Path.Direction.CW)
                }
                canvas.save()
                canvas.rotate(-16f, cx, cy)
                canvas.clipPath(clipPath)
                canvas.drawOval(RectF(cx - r * 2.25f, cy - r * 0.52f, cx + r * 2.25f, cy + r * 0.52f), ringFront)
                canvas.restore()
                // Stars
                val star = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt() }
                val rnd = java.util.Random(42)
                for (i in 0 until 60) {
                    val sx = rnd.nextFloat() * w
                    val sy = rnd.nextFloat() * h
                    canvas.drawCircle(sx, sy, 1.2f + rnd.nextFloat() * 1.8f, star)
                }
            }
            else -> {
                val shift = (kotlin.math.sin(phase) * 0.5f + 0.5f)
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(
                        0xFF050816.toInt(),
                        0xFF0EA5E9.toInt(),
                        0xFF6366F1.toInt(),
                        0xFFEC4899.toInt()
                    ),
                    floatArrayOf(0f, 0.35f + shift * 0.1f, 0.7f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * (0.5f + 0.16f * kotlin.math.sin(phase)), h * (0.35f + 0.10f * kotlin.math.cos(phase)), w * 0.56f, 0x60FFFFFF)
                drawGlassBlob(canvas, w * (0.35f + 0.12f * kotlin.math.cos(phase)), h * (0.68f + 0.06f * kotlin.math.sin(phase)), w * 0.46f, 0x5564D2FF)
            }
        }
    }

    private fun drawGlassBlob(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.RadialGradient(
            cx, cy, radius,
            intArrayOf(color, color and 0x00FFFFFF), null,
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, p)
    }
}
