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
import android.graphics.Color as AndroidColor

data class AppEntry(
    val label: String,
    val packageName: String,
    val activityName: String
)

object Prefs {
    private const val NAME = "ios27_launcher_prefs_v2"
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
    private val cache = LruCache<String, ImageBitmap>(180)

    fun clearCache() = cache.evictAll()

    fun customIconFile(context: Context, pkg: String): File {
        val dir = File(context.filesDir, "custom_icons")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "${pkg.replace('.', '_')}.png")
    }

    fun saveCustomIcon(context: Context, pkg: String, bitmap: Bitmap) {
        try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 144, 144, true)
            customIconFile(context, pkg).outputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            clearCache()
        } catch (_: Exception) {}
    }

    fun loadIcon(
        context: Context,
        app: AppEntry,
        iconStyle: String,
        packPkg: String,
        sizePx: Int = 144
    ): ImageBitmap {
        val key = "${app.packageName}|$iconStyle|$packPkg|$sizePx|${customIconFile(context, app.packageName).lastModified()}"
        cache.get(key)?.let { return it }

        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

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

        // iOS 27 Liquid Glass icon
        val pair = ios27Colors(app)
        val c1 = pair.first
        val c2 = pair.second

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                intArrayOf(c1, c2), null, android.graphics.Shader.TileMode.CLAMP
            )
        }
        val clipPath = buildSquirclePath(sizePx.toFloat())
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), bgPaint)

        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.RadialGradient(
                sizePx * 0.25f, sizePx * 0.18f, sizePx * 0.75f,
                intArrayOf(0x66FFFFFF, 0x00FFFFFF), null,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), glow)

        val refl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, sizePx * 0.55f, 0f, sizePx.toFloat(),
                intArrayOf(0x00FFFFFF, 0x22FFFFFF), null,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), refl)

        drawIosGlyph(canvas, app.packageName, app.label, sizePx.toFloat())

        val spec = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x28FFFFFF
            strokeWidth = sizePx * 0.09f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(sizePx * 0.12f, sizePx * 0.28f, sizePx * 0.52f, sizePx * 0.20f, spec)
        canvas.restore()

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.025f
            color = 0x55FFFFFF
        }
        canvas.drawPath(clipPath, border)

        val ib = bmp.asImageBitmap()
        cache.put(key, ib)
        return ib
    }

    private fun drawSquircleBitmap(canvas: Canvas, src: Bitmap, sizePx: Int) {
        val scaled = Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
        val path = buildSquirclePath(sizePx.toFloat())
        canvas.save()
        canvas.clipPath(path)
        canvas.drawBitmap(scaled, 0f, 0f, null)

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, sizePx * 0.55f,
            intArrayOf(0x30FFFFFF, 0x00FFFFFF), null,
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), p)
        canvas.restore()

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.025f
            color = 0x40FFFFFF
        }
        canvas.drawPath(path, border)
    }

    private fun buildSquirclePath(size: Float): Path {
        val r = size * 0.24f
        val path = Path()
        path.moveTo(r, 0f)
        path.lineTo(size - r, 0f)
        path.cubicTo(size - r * 0.4f, 0f, size, r * 0.4f, size, r)
        path.lineTo(size, size - r)
        path.cubicTo(size, size - r * 0.4f, size - r * 0.4f, size, size - r, size)
        path.lineTo(r, size)
        path.cubicTo(r * 0.4f, size, 0f, size - r * 0.4f, 0f, size - r)
        path.lineTo(0f, r)
        path.cubicTo(0f, r * 0.4f, r * 0.4f, 0f, r, 0f)
        path.close()
        return path
    }

    private fun ios27Colors(app: AppEntry): Pair<Int, Int> {
        val s = (app.packageName + app.label).lowercase()
        return when {
            s.contains("phone") || s.contains("dialer") || s.contains("contact") ->
                0xFF34C759.toInt() to 0xFF00C7BE.toInt()
            s.contains("message") || s.contains("mms") || s.contains("sms") ->
                0xFF5BE36B.toInt() to 0xFF28CD41.toInt()
            s.contains("chrome") || s.contains("browser") || s.contains("internet") ->
                0xFF0A84FF.toInt() to 0xFF64D2FF.toInt()
            s.contains("camera") ->
                0xFF3A3A3C.toInt() to 0xFF8E8E93.toInt()
            s.contains("photo") || s.contains("gallery") ->
                0xFFFF9F0A.toInt() to 0xFFFF2D55.toInt()
            s.contains("setting") ->
                0xFF636366.toInt() to 0xFF1C1C1E.toInt()
            s.contains("calc") ->
                0xFFFF9F0A.toInt() to 0xFFFF3B30.toInt()
            s.contains("note") ->
                0xFFFFD60A.toInt() to 0xFFFF9500.toInt()
            s.contains("clock") ->
                0xFF1C1C1E.toInt() to 0xFF48484A.toInt()
            s.contains("music") || s.contains("spotify") ->
                0xFFFF375F.toInt() to 0xFFAF52DE.toInt()
            s.contains("weather") ->
                0xFF32ADE6.toInt() to 0xFF007AFF.toInt()
            s.contains("file") || s.contains("manager") ->
                0xFF5AC8FA.toInt() to 0xFF0A84FF.toInt()
            s.contains("calendar") ->
                0xFFFF3B30.toInt() to 0xFFFF453A.toInt()
            s.contains("mail") ->
                0xFF007AFF.toInt() to 0xFF5856D6.toInt()
            else -> {
                val hue = (app.packageName.hashCode() and 0x7FFFFFFF) % 360
                val c1 = AndroidColor.HSVToColor(floatArrayOf(hue.toFloat(), 0.62f, 0.95f))
                val c2 = AndroidColor.HSVToColor(floatArrayOf(((hue + 35) % 360).toFloat(), 0.78f, 0.72f))
                c1 to c2
            }
        }
    }

    private fun drawIosGlyph(canvas: Canvas, pkg: String, label: String, size: Float) {
        val s = (pkg + label).lowercase()
        val cx = size / 2f
        val cy = size / 2f
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            this.style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            this.style = Paint.Style.STROKE
            strokeWidth = size * 0.075f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val r = size * 0.24f
        when {
            s.contains("phone") || s.contains("dialer") -> {
                val p = Path().apply {
                    moveTo(cx - r * 0.7f, cy - r * 0.55f)
                    cubicTo(cx - r * 0.2f, cy + r * 0.1f, cx + r * 0.1f, cy + r * 0.4f, cx + r * 0.7f, cy + r * 0.7f)
                }
                canvas.drawPath(p, stroke)
                canvas.drawCircle(cx + r * 0.55f, cy + r * 0.55f, r * 0.18f, white)
                canvas.drawCircle(cx - r * 0.55f, cy - r * 0.55f, r * 0.18f, white)
            }
            s.contains("message") || s.contains("sms") || s.contains("mms") -> {
                val rect = RectF(cx - r, cy - r * 0.85f, cx + r, cy + r * 0.55f)
                canvas.drawRoundRect(rect, r * 0.45f, r * 0.45f, white)
                val tail = Path().apply {
                    moveTo(cx - r * 0.3f, cy + r * 0.45f)
                    lineTo(cx - r * 0.55f, cy + r * 0.95f)
                    lineTo(cx + r * 0.05f, cy + r * 0.5f)
                    close()
                }
                canvas.drawPath(tail, white)
            }
            s.contains("camera") -> {
                canvas.drawCircle(cx, cy, r * 0.75f, stroke)
                canvas.drawCircle(cx, cy, r * 0.28f, white)
                canvas.drawRoundRect(RectF(cx - r, cy - r * 0.85f, cx - r * 0.3f, cy - r * 0.55f), r * 0.12f, r * 0.12f, white)
            }
            s.contains("setting") -> {
                canvas.drawCircle(cx, cy, r * 0.65f, stroke)
                canvas.drawCircle(cx, cy, r * 0.25f, white)
                for (i in 0 until 8) {
                    val a = Math.toRadians((i * 45).toDouble())
                    val x1 = cx + kotlin.math.cos(a).toFloat() * r * 0.72f
                    val y1 = cy + kotlin.math.sin(a).toFloat() * r * 0.72f
                    val x2 = cx + kotlin.math.cos(a).toFloat() * r * 0.98f
                    val y2 = cy + kotlin.math.sin(a).toFloat() * r * 0.98f
                    canvas.drawLine(x1, y1, x2, y2, stroke)
                }
            }
            s.contains("calc") -> {
                for (row in 0 until 2) for (col in 0 until 2) {
                    val x = cx - r * 0.65f + col * r * 0.85f
                    val y = cy - r * 0.55f + row * r * 0.85f
                    canvas.drawCircle(x, y, r * 0.22f, white)
                }
            }
            s.contains("music") || s.contains("spotify") -> {
                canvas.drawCircle(cx - r * 0.35f, cy + r * 0.55f, r * 0.26f, white)
                canvas.drawCircle(cx + r * 0.45f, cy + r * 0.35f, r * 0.26f, white)
                canvas.drawLine(cx - r * 0.1f, cy + r * 0.5f, cx - r * 0.1f, cy - r * 0.65f, stroke)
                canvas.drawLine(cx + r * 0.7f, cy + r * 0.3f, cx + r * 0.7f, cy - r * 0.85f, stroke)
                canvas.drawLine(cx - r * 0.1f, cy - r * 0.65f, cx + r * 0.7f, cy - r * 0.85f, stroke)
            }
            s.contains("photo") || s.contains("gallery") -> {
                val cols = listOf(
                    0xFFFFCC00.toInt(), 0xFFFF9500.toInt(), 0xFFFF3B30.toInt(),
                    0xFFAF52DE.toInt(), 0xFF007AFF.toInt(), 0xFF34C759.toInt()
                )
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                for (i in 0 until 6) {
                    val a = Math.toRadians((i * 60).toDouble())
                    p.color = cols[i]
                    canvas.drawCircle(
                        cx + kotlin.math.cos(a).toFloat() * r * 0.48f,
                        cy + kotlin.math.sin(a).toFloat() * r * 0.48f,
                        r * 0.34f, p
                    )
                }
            }
            s.contains("clock") -> {
                canvas.drawCircle(cx, cy, r * 0.9f, stroke)
                canvas.drawLine(cx, cy, cx, cy - r * 0.55f, stroke)
                canvas.drawLine(cx, cy, cx + r * 0.42f, cy + r * 0.15f, stroke)
            }
            s.contains("weather") -> {
                canvas.drawCircle(cx - r * 0.25f, cy - r * 0.25f, r * 0.45f, white)
                val cloud = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEAF6FF.toInt() }
                canvas.drawCircle(cx + r * 0.15f, cy + r * 0.2f, r * 0.42f, cloud)
                canvas.drawCircle(cx - r * 0.3f, cy + r * 0.3f, r * 0.36f, cloud)
                canvas.drawRoundRect(RectF(cx - r * 0.45f, cy + r * 0.1f, cx + r * 0.6f, cy + r * 0.65f), r * 0.25f, r * 0.25f, cloud)
            }
            s.contains("note") -> {
                val rect = RectF(cx - r * 0.85f, cy - r * 0.9f, cx + r * 0.85f, cy + r * 0.9f)
                canvas.drawRoundRect(rect, r * 0.25f, r * 0.25f, stroke)
                for (i in 0 until 3) {
                    val y = cy - r * 0.35f + i * r * 0.42f
                    canvas.drawLine(cx - r * 0.5f, y, cx + r * 0.5f, y, stroke)
                }
            }
            s.contains("file") -> {
                val p = Path().apply {
                    moveTo(cx - r * 0.9f, cy - r * 0.6f)
                    lineTo(cx - r * 0.2f, cy - r * 0.6f)
                    lineTo(cx, cy - r * 0.35f)
                    lineTo(cx + r * 0.9f, cy - r * 0.35f)
                    lineTo(cx + r * 0.9f, cy + r * 0.75f)
                    lineTo(cx - r * 0.9f, cy + r * 0.75f)
                    close()
                }
                canvas.drawPath(p, white)
            }
            else -> {
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFFFFF.toInt()
                    textSize = size * 0.42f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val letter = label.trim().take(1).uppercase().ifBlank { "A" }
                val fm = tp.fontMetrics
                val baseline = cy - (fm.ascent + fm.descent) / 2f
                canvas.drawText(letter, cx, baseline, tp)
                val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = size * 0.025f
                    color = 0x33FFFFFF
                }
                canvas.drawCircle(cx, cy, r * 0.88f, ring)
            }
        }
    }
}

object WallpaperEngine {
    val titles = listOf(
        "Aurora Liquid",
        "Titanium Dark",
        "Ocean Glass",
        "Sunset Bloom",
        "Graphite Minimal",
        "Violet Nebula",
        "Emerald Wave",
        "Dynamic Live Glass"
    )

    fun drawGradient(canvas: Canvas, w: Float, h: Float, id: Int, phase: Float = 0f) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (id % 8) {
            0 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF0B1026.toInt(), 0xFF163A7A.toInt(), 0xFF3AA6FF.toInt(), 0xFF8A5CFF.toInt()),
                    floatArrayOf(0f, 0.35f, 0.72f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * (0.75f + 0.04f * kotlin.math.sin(phase)), h * 0.22f, w * 0.45f, 0x55FFFFFF)
                drawGlassBlob(canvas, w * 0.2f, h * (0.72f + 0.04f * kotlin.math.cos(phase)), w * 0.55f, 0x4464D2FF)
            }
            1 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(0xFF0C0C0E.toInt(), 0xFF1C1C1E.toInt(), 0xFF2C2C2E.toInt()),
                    null, android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.5f, h * (0.32f + 0.03f * kotlin.math.sin(phase)), w * 0.62f, 0x22FFFFFF)
            }
            2 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF021B2F.toInt(), 0xFF064663.toInt(), 0xFF0A84FF.toInt(), 0xFF5AC8FA.toInt()),
                    floatArrayOf(0f, 0.4f, 0.75f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.72f, h * 0.26f, w * 0.48f, 0x44FFFFFF)
            }
            3 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF1A0B2E.toInt(), 0xFF6B2D8B.toInt(), 0xFFFF6B6B.toInt(), 0xFFFFD166.toInt()),
                    floatArrayOf(0f, 0.38f, 0.75f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.25f, h * 0.25f, w * 0.42f, 0x40FFD166)
            }
            4 -> {
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(0xFF111214.toInt(), 0xFF222326.toInt(), 0xFF3A3B40.toInt()),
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
                p.shader = android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(0xFF031A14.toInt(), 0xFF064E3B.toInt(), 0xFF10B981.toInt(), 0xFF6EE7B7.toInt()),
                    floatArrayOf(0f, 0.4f, 0.75f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, p)
                drawGlassBlob(canvas, w * 0.3f, h * 0.3f, w * 0.5f, 0x44A7F3D0)
            }
            else -> {
                // Dynamic Live Glass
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
                drawGlassBlob(canvas, w * (0.5f + 0.18f * kotlin.math.sin(phase)), h * (0.35f + 0.12f * kotlin.math.cos(phase)), w * 0.55f, 0x55FFFFFF)
                drawGlassBlob(canvas, w * (0.35f + 0.15f * kotlin.math.cos(phase)), h * (0.68f + 0.08f * kotlin.math.sin(phase)), w * 0.45f, 0x4464D2FF)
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
