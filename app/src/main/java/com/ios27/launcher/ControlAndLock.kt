package com.ios27.launcher

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class NotifItem(
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postTime: Long
)

object NotificationRepository {
    private val _items = MutableStateFlow<List<NotifItem>>(emptyList())
    val items = _items.asStateFlow()

    fun sync(list: List<NotifItem>) { _items.value = list }
}

class LauncherNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() { refresh() }
    override fun onNotificationPosted(sbn: StatusBarNotification) { refresh() }
    override fun onNotificationRemoved(sbn: StatusBarNotification) { refresh() }

    private fun refresh() {
        try {
            val active = activeNotifications ?: return
            val pm = packageManager
            val list = active
                .filter { it.packageName != packageName }
                .map {
                    val ex = it.notification.extras
                    val appName = try {
                        pm.getApplicationLabel(pm.getApplicationInfo(it.packageName, 0)).toString()
                    } catch (_: Exception) {
                        it.packageName
                    }
                    NotifItem(
                        packageName = it.packageName,
                        appLabel = appName,
                        title = ex.getCharSequence("android.title")?.toString().orEmpty(),
                        text = ex.getCharSequence("android.text")?.toString().orEmpty(),
                        postTime = it.postTime
                    )
                }
                .sortedByDescending { it.postTime }
            NotificationRepository.sync(list)
        } catch (_: Exception) {}
    }
}

object SystemController {
    private var torchOn = false

    fun toggleTorch(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cam ->
                cm.getCameraCharacteristics(cam)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false
            torchOn = !torchOn
            cm.setTorchMode(id, torchOn)
            torchOn
        } catch (_: Exception) {
            Toast.makeText(context, "Flashlight butuh izin Kamera", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun getTorchState(): Boolean = torchOn

    fun toggleWifi(context: Context): Boolean {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val next = !wm.isWifiEnabled
            @Suppress("DEPRECATION")
            wm.isWifiEnabled = next
            true
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
            false
        }
    }

    fun isWifiEnabled(context: Context): Boolean {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wm.isWifiEnabled
        } catch (_: Exception) { false }
    }

    fun isRotationLocked(context: Context): Boolean {
        return try {
            Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 0
        } catch (_: Exception) { false }
    }

    fun toggleRotationLock(context: Context): Boolean {
        return try {
            val current = Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
            val next = if (current == 1) 0 else 1
            Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, next)
            next == 0
        } catch (_: Exception) {
            openDisplay(context)
            false
        }
    }

    fun openWifi(context: Context) = safeStart(context, Settings.ACTION_WIFI_SETTINGS)
    fun openBluetooth(context: Context) = safeStart(context, Settings.ACTION_BLUETOOTH_SETTINGS)
    fun openAirplane(context: Context) = safeStart(context, Settings.ACTION_AIRPLANE_MODE_SETTINGS)
    fun openDataUsage(context: Context) = safeStart(context, Settings.ACTION_DATA_USAGE_SETTINGS)
    fun openBatterySaver(context: Context) = safeStart(context, Settings.ACTION_BATTERY_SAVER_SETTINGS)
    fun openDisplay(context: Context) = safeStart(context, Settings.ACTION_DISPLAY_SETTINGS)
    fun openNotificationAccess(context: Context) = safeStart(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    fun openCast(context: Context) = safeStart(context, Settings.ACTION_CAST_SETTINGS)

    private fun safeStart(context: Context, action: String) {
        try { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    fun setVolumePercent(context: Context, percent: Float) {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0f, 1f) * max).toInt(), 0)
        } catch (_: Exception) {}
    }

    fun getVolumePercent(context: Context): Float {
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) 0.5f else am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        } catch (_: Exception) { 0.5f }
    }

    fun setBrightnessPercent(context: Context, percent: Float) {
        try {
            val p = (percent.coerceIn(0.01f, 1f) * 255).toInt()
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, p)
        } catch (_: Exception) {
            Toast.makeText(context, "Atur kecerahan lewat panel sistem", Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleDnd(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val current = nm.currentInterruptionFilter
            val next = if (current == NotificationManager.INTERRUPTION_FILTER_ALL)
                NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else
                NotificationManager.INTERRUPTION_FILTER_ALL
            nm.setInterruptionFilter(next)
        } catch (_: Exception) {
            safeStart(context, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        }
    }
}

class LockScreenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (!km.isKeyguardSecure) km.requestDismissKeyguard(this, null)
        } catch (_: Exception) {}

        setContent {
            val context = LocalContext.current
            var now by remember { mutableStateOf(Date()) }
            LaunchedEffect(Unit) {
                while (true) {
                    kotlinx.coroutines.delay(1000)
                    now = Date()
                }
            }
            val timeStr = remember(now) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(now) }
            val dateStr = remember(now) { SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now) }
            val wpId = Prefs.getInt(context, "lock_wallpaper", 6)
            val notifs by NotificationRepository.items.collectAsState()
            var torch by remember { mutableStateOf(SystemController.getTorchState()) }
            var dragAccum by remember { mutableStateOf(0f) }

            val dragOffset by animateFloatAsState(targetValue = if (dragAccum < -80f) -400f else 0f, label = "unlock")

            BackHandler { finish() }

            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = dragOffset }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragAccum < -80f) finish()
                                dragAccum = 0f
                            },
                            onVerticalDrag = { _, delta -> dragAccum += delta }
                        )
                    }
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    WallpaperEngine.drawGradient(
                        drawContext.canvas.nativeCanvas,
                        size.width,
                        size.height,
                        wpId
                    )
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.40f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.65f)
                                )
                            )
                        )
                )

                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(16.dp))
                    // Lock icon
                    Text("🔒", color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    // Date ABOVE time (iOS style)
                    Text(
                        dateStr,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        timeStr,
                        color = Color.White,
                        fontSize = 86.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-2).sp
                    )

                    Spacer(Modifier.height(14.dp))
                    // Lock Screen widgets row
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(12.dp)
                        ) {
                            Text("☀ 27°", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Cerah • Jakarta", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                        }
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(12.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            val b = rememberBatteryPercent()
                            Text("🔋 $b%", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Baterai", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    if (notifs.isNotEmpty()) {
                        LazyColumn(
                            Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(notifs.take(4)) { n ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White.copy(alpha = 0.14f))
                                        .padding(12.dp)
                                ) {
                                    Text(n.appLabel, color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                                    if (n.title.isNotBlank()) Text(
                                        n.title,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (n.text.isNotBlank()) Text(
                                        n.text,
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        Text("Tidak ada notifikasi", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Geser ke atas untuk membuka kunci", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                    Spacer(Modifier.height(16.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LockQuickButton(
                            label = "🔦",
                            active = torch
                        ) {
                            torch = SystemController.toggleTorch(context)
                        }
                        LockQuickButton(label = "📷", active = false) {
                            try {
                                val i = Intent("android.media.action.STILL_IMAGE_CAMERA")
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(i)
                            } catch (_: Exception) {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LockQuickButton(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(60.dp)
            .clip(CircleShape)
            .background(if (active) Color.White.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.42f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 20.sp)
    }
}

@Composable
fun rememberBatteryPercent(): Int {
    val context = LocalContext.current
    var pct by remember { mutableStateOf(85) }
    DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent != null) {
                    val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) pct = (level * 100) / scale
                }
            }
        }
        val filter = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = try { context.registerReceiver(receiver, filter) } catch (_: Exception) { null }
        if (sticky != null) {
            val level = sticky.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = sticky.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) pct = (level * 100) / scale
        }
        onDispose {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        }
    }
    return pct
}
