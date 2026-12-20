package com.momlauncher.app

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.momlauncher.app.ui.theme.MomLauncherTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Screen {
    HOME, PHONE, CAMERA, MESSAGES, ALL_APPS
}

private data class AppEntry(
    val label: String,
    val packageName: String
)

private data class HomeTile(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

private data class BatteryInfo(
    val percent: Int,
    val isCharging: Boolean
)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var torchOn = false

    private val phonePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            phonePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }

        tts = TextToSpeech(this, this)

        setContent {
            var currentScreen by remember { mutableStateOf(Screen.HOME) }
            var flashlightEnabled by remember { mutableStateOf(false) }

            MomLauncherTheme(highContrastDark = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black
                ) {
                    BackHandler(enabled = currentScreen != Screen.HOME) {
                        currentScreen = Screen.HOME
                    }

                    when (currentScreen) {
                        Screen.HOME -> HomeScreen(
                            flashlightEnabled = flashlightEnabled,
                            onToggleFlashlight = {
                                flashlightEnabled = toggleTorch(!flashlightEnabled)
                            },
                            onToggleWifi = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    startActivity(Intent(Settings.Panel.ACTION_WIFI))
                                } else {
                                    @Suppress("DEPRECATION")
                                    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                                    @Suppress("DEPRECATION")
                                    wm.isWifiEnabled = !wm.isWifiEnabled
                                }
                            },
                            onLongPressWifi = {
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    Intent(Settings.Panel.ACTION_WIFI)
                                } else {
                                    Intent(Settings.ACTION_WIFI_SETTINGS)
                                }
                                startActivity(intent)
                            },
                            onToggleData = {
                                try {
                                    val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        val method = tm.javaClass.getMethod("setDataEnabled", Boolean::class.javaPrimitiveType)
                                        method.invoke(tm, !isMobileDataEnabled(this))
                                    } else {
                                        startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
                                    }
                                } catch (_: Exception) {
                                    startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
                                }
                            },
                            onLongPressData = {
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                                } else {
                                    Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
                                }
                                startActivity(intent)
                            },
                            onToggleAirplane = {
                                startActivity(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
                            },
                            onToggleBluetooth = {
                                try {
                                    val bm = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                                    val adapter = bm.adapter
                                    if (adapter != null) {
                                        @Suppress("DEPRECATION")
                                        if (adapter.isEnabled) adapter.disable() else adapter.enable()
                                    } else {
                                        startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                                    }
                                } catch (_: Exception) {
                                    startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                                }
                            },
                            onLongPressBluetooth = {
                                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            },
                            onToggleSound = {
                                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                try {
                                    if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                                        am.ringerMode = AudioManager.RINGER_MODE_SILENT
                                        am.setStreamVolume(AudioManager.STREAM_RING, 0, 0)
                                    } else {
                                        am.ringerMode = AudioManager.RINGER_MODE_NORMAL
                                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_RING)
                                        am.setStreamVolume(AudioManager.STREAM_RING, maxVol, 0)
                                    }
                                } catch (_: Exception) {
                                    startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
                                }
                            },
                            onOpenNotificationSettings = {
                                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            },
                            onOpenPhone = { currentScreen = Screen.PHONE },
                            onOpenCamera = { currentScreen = Screen.CAMERA },
                            onOpenMessages = { currentScreen = Screen.MESSAGES },
                            onOpenAllApps = { currentScreen = Screen.ALL_APPS },
                            onLaunchPackage = { pkg -> launchByPackageOrFallback(pkg) }
                        )

                        Screen.PHONE -> PhoneScreen(
                            onBack = { currentScreen = Screen.HOME },
                            onDial = { number ->
                                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
                            }
                        )

                        Screen.CAMERA -> CameraScreen(
                            onBack = { currentScreen = Screen.HOME }
                        )

                        Screen.MESSAGES -> MessagesScreen(
                            onBack = { currentScreen = Screen.HOME },
                            onOpenSms = {
                                val intent = Intent(Intent.ACTION_MAIN).apply {
                                    addCategory(Intent.CATEGORY_APP_MESSAGING)
                                }
                                startActivity(intent)
                            }
                        )

                        Screen.ALL_APPS -> AllAppsScreen(
                            onBack = { currentScreen = Screen.HOME },
                            onLaunchApp = { app ->
                                packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                                    startActivity(it)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            ttsReady = true
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun toggleTorch(enable: Boolean): Boolean {
        return try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull() ?: return false
            cm.setTorchMode(cameraId, enable)
            torchOn = enable
            enable
        } catch (_: Exception) {
            false
        }
    }

    private fun launchByPackageOrFallback(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent != null) {
            startActivity(intent)
        }
    }
}

@Composable
private fun HomeScreen(
    flashlightEnabled: Boolean,
    onToggleFlashlight: () -> Unit,
    onToggleWifi: () -> Unit,
    onLongPressWifi: () -> Unit,
    onToggleData: () -> Unit,
    onLongPressData: () -> Unit,
    onToggleAirplane: () -> Unit,
    onToggleBluetooth: () -> Unit,
    onLongPressBluetooth: () -> Unit,
    onToggleSound: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenPhone: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenAllApps: () -> Unit,
    onLaunchPackage: (String) -> Unit
) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    var battery by remember { mutableStateOf(getBatteryInfo(context)) }
    var sims by remember { mutableStateOf(getSimNames(context)) }
    var wifiOn by remember { mutableStateOf(isWifiEnabled(context)) }
    var dataOn by remember { mutableStateOf(isMobileDataEnabled(context)) }
    var airplaneOn by remember { mutableStateOf(isAirplaneModeOn(context)) }
    var btOn by remember { mutableStateOf(isBluetoothEnabled(context)) }
    var soundOn by remember { mutableStateOf(isSoundOn(context)) }
    val notifications by MomNotificationListener.notifications.collectAsState()
    val notifAccessGranted = remember(now) { isNotificationServiceEnabled(context) }

    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            battery = getBatteryInfo(context)
            sims = getSimNames(context)
            wifiOn = isWifiEnabled(context)
            dataOn = isMobileDataEnabled(context)
            airplaneOn = isAirplaneModeOn(context)
            btOn = isBluetoothEnabled(context)
            soundOn = isSoundOn(context)
            delay(3_000L)
        }
    }

    val timeText = remember(now) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
    }

    val tiles = listOf(
        HomeTile("Phone", Icons.Default.Call, onOpenPhone),
        HomeTile("Camera", Icons.Default.CameraAlt, onOpenCamera),
        HomeTile("Msgs", Icons.Default.Message, onOpenMessages),
        HomeTile("WhatsApp", Icons.Default.Chat) { onLaunchPackage("com.whatsapp") },
        HomeTile("Photos", Icons.Default.Photo) { onLaunchPackage("com.google.android.apps.photos") },
        HomeTile("Facebook", Icons.Default.ThumbUp) { onLaunchPackage("com.facebook.katana") },
        HomeTile("GPay", Icons.Default.AccountBalanceWallet) { onLaunchPackage("com.google.android.apps.nbu.paisa.user") },
        HomeTile("Insta", Icons.Default.PhotoCamera) { onLaunchPackage("com.instagram.android") },
        HomeTile("JK MPAY", Icons.Default.AccountBalance) { onLaunchPackage("com.jkb.mpay") }
    )

    val batteryColor = if (battery.isCharging) Color(0xFF00E676) else Color.White

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Top Status Bar: Time | Battery | SIM 1 & SIM 2 (scales proportionally)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.11f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                modifier = Modifier.weight(1.15f).fillMaxHeight(),
                color = Color(0xFF121212),
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(10.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = timeText,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }

            Surface(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                color = Color(0xFF121212),
                border = BorderStroke(2.dp, batteryColor),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (battery.isCharging) Icons.Default.Bolt else Icons.Default.BatteryFull,
                        contentDescription = null,
                        tint = batteryColor,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        "${battery.percent}%",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = batteryColor
                    )
                }
            }

            Surface(
                modifier = Modifier.weight(1.2f).fillMaxHeight(),
                color = Color(0xFF121212),
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(10.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.SignalCellularAlt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            sims.first,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.SignalCellularAlt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            sims.second,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 2. Quick Toggles Row (6 icons with live status colors)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.09f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickToggleButton(Icons.Default.Wifi, "Wi-Fi", wifiOn, onToggleWifi, onLongPressWifi, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(Icons.Default.SwapVert, "Data", dataOn, onToggleData, onLongPressData, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(Icons.Default.AirplanemodeActive, "Flight", airplaneOn, onToggleAirplane, {}, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(Icons.Default.Bluetooth, "BT", btOn, onToggleBluetooth, onLongPressBluetooth, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(Icons.Default.FlashlightOn, "Torch", flashlightEnabled, onToggleFlashlight, {}, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(Icons.Default.VolumeUp, "Sound", soundOn, onToggleSound, {}, Modifier.weight(1f).fillMaxHeight())
        }

        // 3. Live Notifications Box (scales proportionally)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.24f)
                .clickable {
                    if (!notifAccessGranted) onOpenNotificationSettings()
                },
            color = Color(0xFF121212),
            border = BorderStroke(2.dp, Color.White),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                if (!notifAccessGranted) {
                    Text(
                        "Tap here to allow Notification Access",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                } else if (notifications.isEmpty()) {
                    Text(
                        "No new notifications",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                } else {
                    notifications.forEachIndexed { index, notif ->
                        Text(
                            text = "• ${notif.title}: ${notif.text}".trimEnd(':', ' '),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable {
                                onLaunchPackage(notif.packageName)
                            }
                        )
                        if (index < notifications.lastIndex) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.3f))
                        }
                    }
                }
            }
        }

        // 4. 3x3 App Grid (fills remaining space evenly)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.46f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tiles.chunked(3).forEach { rowTiles ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowTiles.forEach { tile ->
                        OutlinedButton(
                            onClick = tile.onClick,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(2.dp, Color.White),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            contentPadding = PaddingValues(4.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(tile.icon, contentDescription = tile.label, modifier = Modifier.size(30.dp))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = tile.label,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. ALL APPS Button
        Button(
            onClick = onOpenAllApps,
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.10f),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = Color.Black
            )
        ) {
            Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("ALL APPS", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickToggleButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = Color(0xFF00E676)
    Surface(
        modifier = modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        ),
        color = if (active) activeColor.copy(alpha = 0.2f) else Color(0xFF121212),
        border = BorderStroke(2.dp, if (active) activeColor else Color.White),
        shape = RoundedCornerShape(10.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeColor else Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun PhoneScreen(
    onBack: () -> Unit,
    onDial: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) }
    var keypadInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search Contacts", fontSize = 18.sp) },
                trailingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (tab) {
                0 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CallLogRow("Outgoing 9:12 PM SIM1", "3", Color.White)
                    CallLogRow("Missed Call", "5", Color(0xFFFF5252))
                    CallLogRow("Incoming Call", "1", Color.White)
                }
                1 -> Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = keypadInput.ifEmpty { "Enter Number" },
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    val rows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                        listOf("*", "0", "#")
                    )
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { digit ->
                                OutlinedButton(
                                    onClick = { keypadInput += digit },
                                    modifier = Modifier.weight(1f).height(62.dp),
                                    border = BorderStroke(2.dp, Color.White)
                                ) {
                                    Text(digit, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { if (keypadInput.isNotBlank()) onDial(keypadInput) },
                        modifier = Modifier.fillMaxWidth().height(62.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("CALL", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Contacts", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Tap Keypad to dial any number directly.", fontSize = 18.sp, color = Color.White)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { tab = 0 },
                modifier = Modifier.weight(1f).height(64.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 0) Color.White else Color(0xFF121212),
                    contentColor = if (tab == 0) Color.Black else Color.White
                )
            ) {
                Text("Log", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { tab = 1 },
                modifier = Modifier.weight(1f).height(64.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 1) Color.White else Color(0xFF121212),
                    contentColor = if (tab == 1) Color.Black else Color.White
                )
            ) {
                Text("KEYPAD", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { tab = 2 },
                modifier = Modifier.weight(1f).height(64.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 2) Color.White else Color(0xFF121212),
                    contentColor = if (tab == 2) Color.Black else Color.White
                )
            ) {
                Text("CONTACT", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun CallLogRow(title: String, badge: String, titleColor: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF121212),
        border = BorderStroke(1.5.dp, Color.White),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = titleColor)
            Surface(shape = CircleShape, color = titleColor) {
                Text(
                    badge,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    color = Color.Black,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun CameraScreen(onBack: () -> Unit) {
    var flashOn by remember { mutableStateOf(false) }
    var frontCamera by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            OutlinedButton(
                onClick = { flashOn = !flashOn },
                modifier = Modifier.weight(1f).height(56.dp),
                border = BorderStroke(2.dp, Color.White)
            ) {
                Text(if (flashOn) "Flash ON" else "Flash OFF", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            OutlinedButton(
                onClick = { frontCamera = !frontCamera },
                modifier = Modifier.weight(1f).height(56.dp),
                border = BorderStroke(2.dp, Color.White)
            ) {
                Text(if (frontCamera) "Front" else "Back", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            color = Color(0xFF111111),
            border = BorderStroke(2.dp, Color.White),
            shape = RoundedCornerShape(16.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("Viewfinder", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { },
                modifier = Modifier.weight(1f).height(76.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
            ) {
                Text("VIDEO", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Button(
                onClick = { },
                modifier = Modifier.weight(1f).height(76.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2))
            ) {
                Text("PHOTO", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

@Composable
private fun MessagesScreen(
    onBack: () -> Unit,
    onOpenSms: () -> Unit
) {
    var search by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search Messages", fontSize = 18.sp) },
                trailingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        CallLogRow("Name  |  Hello bro how...", "3", Color.White)
        CallLogRow("JJ-Bi.. |  Yoo Whatsup..", "4", Color.White)

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = onOpenSms,
            modifier = Modifier.fillMaxWidth().height(64.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
        ) {
            Text("Open System Messages", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AllAppsScreen(
    onBack: () -> Unit,
    onLaunchApp: (AppEntry) -> Unit
) {
    val context = LocalContext.current
    val apps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        pm.queryIntentActivities(intent, 0)
            .map { resolveInfo ->
                AppEntry(
                    label = resolveInfo.loadLabel(pm).toString(),
                    packageName = resolveInfo.activityInfo.packageName
                )
            }
            .filterNot { it.packageName == context.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Button(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Back to Home", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(apps, key = { it.packageName }) { app ->
                OutlinedButton(
                    onClick = { onLaunchApp(app) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(2.dp, Color.White),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Android, contentDescription = null, modifier = Modifier.size(28.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = app.label,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Start
                        )
                    }
                }
            }
        }
    }
}

private fun getBatteryInfo(context: Context): BatteryInfo {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) (level * 100) / scale else 100
    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL
    return BatteryInfo(percent, isCharging)
}

private fun getSimNames(context: Context): Pair<String, String> {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
        != PackageManager.PERMISSION_GRANTED
    ) {
        return "SIM 1" to "SIM 2"
    }
    return try {
        val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        val list = sm.activeSubscriptionInfoList.orEmpty()
        val sim1 = list.getOrNull(0)?.carrierName?.toString()?.ifBlank { "SIM 1" } ?: "SIM 1"
        val sim2 = list.getOrNull(1)?.carrierName?.toString()?.ifBlank { "SIM 2" } ?: "SIM 2"
        sim1 to sim2
    } catch (_: Exception) {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val op = tm.networkOperatorName.ifBlank { "SIM 1" }
        op to "SIM 2"
    }
}

private fun isWifiEnabled(context: Context): Boolean {
    return try {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wm.isWifiEnabled
    } catch (_: Exception) {
        false
    }
}

private fun isMobileDataEnabled(context: Context): Boolean {
    return try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
    } catch (_: Exception) {
        false
    }
}

private fun isAirplaneModeOn(context: Context): Boolean {
    return Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
}

private fun isBluetoothEnabled(context: Context): Boolean {
    return try {
        val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bm.adapter?.isEnabled == true
    } catch (_: Exception) {
        false
    }
}

private fun isSoundOn(context: Context): Boolean {
    return try {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.ringerMode == AudioManager.RINGER_MODE_NORMAL
    } catch (_: Exception) {
        true
    }
}

private fun isNotificationServiceEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
    val cn = ComponentName(context, MomNotificationListener::class.java)
    return flat.contains(cn.flattenToString())
}
