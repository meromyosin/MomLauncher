package com.momlauncher.app

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.speech.tts.TextToSpeech
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.momlauncher.app.ui.theme.MomLauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Screen {
    HOME, PHONE, CAMERA, MESSAGES, ALL_APPS
}

private data class AppEntry(
    val label: String,
    val packageName: String,
    val icon: ImageBitmap? = null
)

private object AppCache {
    @Volatile
    var installedApps: List<AppEntry> = emptyList()
    private val iconCache = mutableMapOf<String, ImageBitmap?>()

    fun getIcon(context: Context, packageName: String): ImageBitmap? {
        synchronized(iconCache) {
            if (iconCache.containsKey(packageName)) return iconCache[packageName]
        }
        val bmp = loadAppIconBitmap(context, packageName)
        synchronized(iconCache) {
            iconCache[packageName] = bmp
        }
        return bmp
    }

    fun preloadAll(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val list = pm.queryIntentActivities(intent, 0)
            .map { resolveInfo ->
                val pkg = resolveInfo.activityInfo.packageName
                AppEntry(
                    label = resolveInfo.loadLabel(pm).toString(),
                    packageName = pkg,
                    icon = getIcon(context, pkg)
                )
            }
            .filterNot { it.packageName == context.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
        installedApps = list
        return list
    }
}

private data class HomeTile(
    val label: String,
    val icon: ImageVector,
    val packageName: String? = null,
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

    private val permissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val neededPermissions = arrayOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_SMS
        ).filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (neededPermissions.isNotEmpty()) {
            permissionsLauncher.launch(neededPermissions.toTypedArray())
        }

        tts = TextToSpeech(this, this)

        setContent {
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    if (AppCache.installedApps.isEmpty()) {
                        AppCache.preloadAll(applicationContext)
                    }
                }
            }
            var currentScreen by remember { mutableStateOf(Screen.HOME) }
            var flashlightEnabled by remember { mutableStateOf(false) }

            MomLauncherTheme(highContrastDark = true) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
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
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    Intent(Settings.Panel.ACTION_WIFI)
                                } else {
                                    Intent(Settings.ACTION_WIFI_SETTINGS)
                                }
                                startActivity(intent)
                            },
                            onLongPressWifi = {
                                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                            },
                            onToggleData = {
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                                } else {
                                    Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
                                }
                                startActivity(intent)
                            },
                            onLongPressData = {
                                startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
                            },
                            onToggleSound = {
                                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                try {
                                    val currentVol = am.getStreamVolume(AudioManager.STREAM_RING)
                                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_RING)
                                    if (currentVol > 0) {
                                        am.setStreamVolume(AudioManager.STREAM_RING, 0, AudioManager.FLAG_SHOW_UI)
                                        false
                                    } else {
                                        am.setStreamVolume(AudioManager.STREAM_RING, maxVol, AudioManager.FLAG_SHOW_UI)
                                        true
                                    }
                                } catch (_: Exception) {
                                    startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
                                    isSoundOn(this)
                                }
                            },
                            onLongPressSound = {
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    Intent(Settings.Panel.ACTION_VOLUME)
                                } else {
                                    Intent(Settings.ACTION_SOUND_SETTINGS)
                                }
                                startActivity(intent)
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
                                val uri = Uri.parse("tel:$number")
                                val hasCallPerm = ContextCompat.checkSelfPermission(
                                    this,
                                    Manifest.permission.CALL_PHONE
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasCallPerm) {
                                    startActivity(Intent(Intent.ACTION_CALL, uri))
                                } else {
                                    permissionsLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE))
                                    startActivity(Intent(Intent.ACTION_DIAL, uri))
                                }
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
            val flashIds = cm.cameraIdList.filter { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }.sortedByDescending { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
            for (id in flashIds) {
                try {
                    cm.setTorchMode(id, enable)
                    torchOn = enable
                    return enable
                } catch (_: Exception) { }
            }
            Toast.makeText(this, "Flashlight unavailable", Toast.LENGTH_SHORT).show()
            false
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
private fun AutoFitSingleLineText(
    text: String,
    maxFontSize: TextUnit,
    minFontSize: TextUnit = 12.sp,
    color: Color = Color.White,
    fontWeight: FontWeight = FontWeight.Bold,
    textAlign: TextAlign? = null,
    modifier: Modifier = Modifier
) {
    var fontSize by remember(text, maxFontSize) { mutableStateOf(maxFontSize) }
    var readyToDraw by remember(text, maxFontSize) { mutableStateOf(false) }

    Text(
        text = text,
        fontSize = fontSize,
        fontWeight = fontWeight,
        color = if (readyToDraw) color else Color.Transparent,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = textAlign,
        modifier = modifier,
        onTextLayout = { result ->
            if (result.hasVisualOverflow && fontSize.value > minFontSize.value) {
                fontSize = (fontSize.value - 1f).coerceAtLeast(minFontSize.value).sp
            } else {
                readyToDraw = true
            }
        }
    )
}

@Composable
private fun HomeScreen(
    flashlightEnabled: Boolean,
    onToggleFlashlight: () -> Unit,
    onToggleWifi: () -> Unit,
    onLongPressWifi: () -> Unit,
    onToggleData: () -> Unit,
    onLongPressData: () -> Unit,
    onToggleSound: () -> Boolean,
    onLongPressSound: () -> Unit,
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
    var wifiOn by remember { mutableStateOf(isWifiConnected(context)) }
    var dataOn by remember { mutableStateOf(isMobileDataEnabled(context)) }
    var soundOn by remember { mutableStateOf(isSoundOn(context)) }
    val notifications by MomNotificationListener.notifications.collectAsState()
    val notifAccessGranted = remember(now) { isNotificationServiceEnabled(context) }

    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            battery = getBatteryInfo(context)
            sims = getSimNames(context)
            wifiOn = isWifiConnected(context)
            dataOn = isMobileDataEnabled(context)
            soundOn = isSoundOn(context)
            delay(3_000L)
        }
    }

    val timeText = remember(now) {
        SimpleDateFormat("h:mm", Locale.getDefault()).format(now)
    }
    val dateText = remember(now) {
        SimpleDateFormat("dMMM", Locale.getDefault()).format(now)
    }

    val tiles = listOf(
        HomeTile("Phone", Icons.Default.Call, null, onOpenPhone),
        HomeTile("Camera", Icons.Default.CameraAlt, null, onOpenCamera),
        HomeTile("Msgs", Icons.Default.Message, null, onOpenMessages),
        HomeTile("WhatsApp", Icons.Default.Chat, "com.whatsapp") { onLaunchPackage("com.whatsapp") },
        HomeTile("Photos", Icons.Default.Photo, "app.morphe.android.apps.photos") { onLaunchPackage("app.morphe.android.apps.photos") },
        HomeTile("Facebook", Icons.Default.ThumbUp, "com.facebook.katana") { onLaunchPackage("com.facebook.katana") },
        HomeTile("GPay", Icons.Default.AccountBalanceWallet, "com.google.android.apps.nbu.paisa.user") { onLaunchPackage("com.google.android.apps.nbu.paisa.user") },
        HomeTile("Insta", Icons.Default.PhotoCamera, "com.instagram.android") { onLaunchPackage("com.instagram.android") },
        HomeTile("JK MPAY", Icons.Default.AccountBalance, "com.lcode.jkbmpay") { onLaunchPackage("com.lcode.jkbmpay") }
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
                shape = RoundedCornerShape(0.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    AutoFitSingleLineText(
                        text = timeText,
                        maxFontSize = 42.sp,
                        color = Color.White
                    )
                    AutoFitSingleLineText(
                        text = dateText,
                        maxFontSize = 24.sp,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            Surface(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                color = Color(0xFF121212),
                border = BorderStroke(2.dp, batteryColor),
                shape = RoundedCornerShape(0.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (battery.isCharging) Icons.Default.Bolt else Icons.Default.BatteryFull,
                        contentDescription = null,
                        tint = batteryColor,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    AutoFitSingleLineText(
                        text = "${battery.percent}%",
                        maxFontSize = 36.sp,
                        color = batteryColor
                    )
                }
            }

            Surface(
                modifier = Modifier.weight(1.2f).fillMaxHeight(),
                color = Color(0xFF121212),
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(0.dp)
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
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        AutoFitSingleLineText(
                            text = sims.first,
                            maxFontSize = 24.sp,
                            color = Color.White
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.SignalCellularAlt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        AutoFitSingleLineText(
                            text = sims.second,
                            maxFontSize = 24.sp,
                            color = Color.White
                        )
                    }
                }
            }
        }

        // 2. Quick Toggles Row (Wi-Fi, Mobile Data, Flashlight, Volume)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.09f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickToggleButton(Icons.Default.Wifi, "Wi-Fi", wifiOn, onToggleWifi, onLongPressWifi, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(Icons.Default.SwapVert, "Data", dataOn, onToggleData, onLongPressData, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(Icons.Default.FlashlightOn, "Torch", flashlightEnabled, onToggleFlashlight, {}, Modifier.weight(1f).fillMaxHeight())
            QuickToggleButton(
                icon = if (soundOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                label = "Sound",
                active = soundOn,
                onClick = { soundOn = onToggleSound() },
                onLongClick = onLongPressSound,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                inactiveColor = Color(0xFFFF5252)
            )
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
            shape = RoundedCornerShape(0.dp)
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
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                } else if (notifications.isEmpty()) {
                    Text(
                        "No new notifications",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(notifications, key = { it.key }) { notif ->
                            Text(
                                text = "• ${notif.text.ifBlank { notif.title }}",
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onLaunchPackage(notif.packageName)
                                    }
                            )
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
                            shape = RoundedCornerShape(0.dp),
                            border = BorderStroke(2.dp, Color.White),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            contentPadding = PaddingValues(4.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                val appIcon = remember(tile.packageName) {
                                    tile.packageName?.let { AppCache.getIcon(context, it) }
                                }
                                if (appIcon != null) {
                                    androidx.compose.foundation.Image(
                                        bitmap = appIcon,
                                        contentDescription = tile.label,
                                        modifier = Modifier.size(46.dp)
                                    )
                                } else {
                                    Icon(tile.icon, contentDescription = tile.label, modifier = Modifier.size(46.dp))
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                AutoFitSingleLineText(
                                    text = tile.label,
                                    maxFontSize = 30.sp,
                                    color = Color.White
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
            shape = RoundedCornerShape(0.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White,
                contentColor = Color.Black
            )
        ) {
            Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("ALL APPS", fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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
    modifier: Modifier = Modifier,
    inactiveColor: Color = Color.White
) {
    val activeColor = Color(0xFF00E676)
    val tintColor = if (active) activeColor else inactiveColor
    Surface(
        modifier = modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick
        ),
        color = if (active) activeColor.copy(alpha = 0.2f) else Color(0xFF121212),
        border = BorderStroke(2.dp, tintColor),
        shape = RoundedCornerShape(0.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tintColor,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

private data class CallLogEntry(
    val id: String,
    val displayName: String,
    val number: String,
    val typeLabel: String,
    val timeOnly: String,
    val dateOnly: String,
    val fullDateTime: String,
    val isMissed: Boolean
)

private data class ContactEntry(
    val id: String,
    val name: String,
    val number: String
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneScreen(
    onBack: () -> Unit,
    onDial: (String) -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) }
    var keypadInput by remember { mutableStateOf("") }
    var selectedCallLog by remember { mutableStateOf<CallLogEntry?>(null) }
    var selectedContact by remember { mutableStateOf<ContactEntry?>(null) }

    val callLogs = remember(tab, search) {
        loadCallLogs(context).filter {
            search.isBlank() ||
                it.displayName.contains(search, ignoreCase = true) ||
                it.number.contains(search, ignoreCase = true)
        }
    }
    val contacts = remember(tab, search) {
        loadContacts(context).filter {
            search.isBlank() ||
                it.name.contains(search, ignoreCase = true) ||
                it.number.contains(search, ignoreCase = true)
        }
    }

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
                textStyle = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White),
                placeholder = { Text("Search Contacts", fontSize = 22.sp) },
                trailingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(28.dp)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (tab) {
                0 -> {
                    if (callLogs.isEmpty()) {
                        Text(
                            "No call logs found (or Call Log permission not granted).",
                            fontSize = 18.sp,
                            color = Color.White
                        )
                    } else {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val rowHeight = ((maxHeight - 50.dp) / 6).coerceAtLeast(56.dp)
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(callLogs, key = { it.id }) { entry ->
                                    val color = if (entry.isMissed) Color(0xFFFF5252) else Color.White
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(rowHeight)
                                            .combinedClickable(
                                                onClick = {
                                                    if (entry.number.isNotBlank()) onDial(entry.number)
                                                },
                                                onLongClick = { selectedCallLog = entry }
                                            ),
                                        color = Color(0xFF121212),
                                        border = BorderStroke(1.5.dp, color),
                                        shape = RoundedCornerShape(0.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                entry.displayName,
                                                fontSize = 30.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = color,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    entry.timeOnly,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = color.copy(alpha = 0.9f),
                                                    maxLines = 1
                                                )
                                                Text(
                                                    entry.dateOnly,
                                                    fontSize = 13.sp,
                                                    color = color.copy(alpha = 0.75f),
                                                    maxLines = 1
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Icon(
                                                imageVector = if (entry.typeLabel == "Outgoing") {
                                                    Icons.Default.ArrowUpward
                                                } else {
                                                    Icons.Default.ArrowDownward
                                                },
                                                contentDescription = entry.typeLabel,
                                                tint = color,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Icon(Icons.Default.Call, contentDescription = "Call", tint = color)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        AutoFitSingleLineText(
                            text = keypadInput.ifEmpty { "Enter Number" },
                            maxFontSize = 44.sp,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        if (keypadInput.isNotEmpty()) {
                            IconButton(onClick = { keypadInput = keypadInput.dropLast(1) }) {
                                Icon(Icons.Default.Backspace, contentDescription = "Delete", tint = Color.White)
                            }
                        }
                    }
                    val rows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                        listOf("*", "0", "#")
                    )
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { digit ->
                                OutlinedButton(
                                    onClick = { keypadInput += digit },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    shape = RoundedCornerShape(0.dp),
                                    border = BorderStroke(2.dp, Color.White)
                                ) {
                                    Text(digit, fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { if (keypadInput.isNotBlank()) onDial(keypadInput) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp),
                        shape = RoundedCornerShape(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("CALL", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                }
                else -> {
                    if (contacts.isEmpty()) {
                        Text(
                            "No contacts found (or Contacts permission not granted).",
                            fontSize = 18.sp,
                            color = Color.White
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(contacts, key = { it.id }) { contact ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = { onDial(contact.number) },
                                            onLongClick = { selectedContact = contact }
                                        ),
                                    color = Color(0xFF121212),
                                    border = BorderStroke(1.5.dp, Color.White),
                                    shape = RoundedCornerShape(0.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                contact.name,
                                                fontSize = 30.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                contact.number,
                                                fontSize = 22.sp,
                                                color = Color.White.copy(alpha = 0.8f),
                                                maxLines = 1
                                            )
                                        }
                                        Icon(Icons.Default.Call, contentDescription = "Call", tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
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
                shape = RoundedCornerShape(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 0) Color.White else Color(0xFF121212),
                    contentColor = if (tab == 0) Color.Black else Color.White
                )
            ) {
                AutoFitSingleLineText("Log", maxFontSize = 26.sp, color = if (tab == 0) Color.Black else Color.White)
            }
            Button(
                onClick = { tab = 1 },
                modifier = Modifier.weight(1f).height(64.dp),
                shape = RoundedCornerShape(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 1) Color.White else Color(0xFF121212),
                    contentColor = if (tab == 1) Color.Black else Color.White
                )
            ) {
                AutoFitSingleLineText("KEYPAD", maxFontSize = 26.sp, color = if (tab == 1) Color.Black else Color.White)
            }
            Button(
                onClick = { tab = 2 },
                modifier = Modifier.weight(1f).height(64.dp),
                shape = RoundedCornerShape(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 2) Color.White else Color(0xFF121212),
                    contentColor = if (tab == 2) Color.Black else Color.White
                )
            ) {
                AutoFitSingleLineText("CONTACT", maxFontSize = 26.sp, color = if (tab == 2) Color.Black else Color.White)
            }
        }
    }

    selectedCallLog?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedCallLog = null },
            containerColor = Color(0xFF121212),
            title = {
                Text(entry.displayName, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Number: ${entry.number.ifBlank { "Unknown" }}", fontSize = 20.sp, color = Color.White)
                    Text("Type: ${entry.typeLabel}", fontSize = 20.sp, color = Color.White)
                    Text("When: ${entry.fullDateTime}", fontSize = 20.sp, color = Color.White)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedCallLog = null
                        if (entry.number.isNotBlank()) onDial(entry.number)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                ) {
                    Text("CALL", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedCallLog = null }) {
                    Text("Close", fontSize = 18.sp, color = Color.White)
                }
            }
        )
    }

    selectedContact?.let { contact ->
        AlertDialog(
            onDismissRequest = { selectedContact = null },
            containerColor = Color(0xFF121212),
            title = {
                Text(contact.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
            },
            text = {
                Text("Number: ${contact.number}", fontSize = 22.sp, color = Color.White)
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedContact = null
                        onDial(contact.number)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                ) {
                    Text("CALL", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedContact = null }) {
                    Text("Close", fontSize = 18.sp, color = Color.White)
                }
            }
        )
    }
}

@Composable
private fun CallLogRow(title: String, badge: String, titleColor: Color) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF121212),
        border = BorderStroke(1.5.dp, Color.White),
        shape = RoundedCornerShape(0.dp)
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
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var flashOn by remember { mutableStateOf(false) }
    var frontCamera by remember { mutableStateOf(false) }
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        hasCameraPerm = perms[Manifest.permission.CAMERA] == true
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val imageCapture = remember { ImageCapture.Builder().build() }
    val recorder = remember { Recorder.Builder().build() }
    val videoCapture = remember { VideoCapture.withOutput(recorder) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var recordingSeconds by remember { mutableStateOf(0) }
    var shutterFlash by remember { mutableStateOf(false) }

    LaunchedEffect(activeRecording) {
        if (activeRecording == null) {
            recordingSeconds = 0
        } else {
            recordingSeconds = 0
            while (activeRecording != null) {
                delay(1_000L)
                recordingSeconds += 1
            }
        }
    }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(150L)
            shutterFlash = false
        }
    }

    LaunchedEffect(hasCameraPerm, frontCamera) {
        if (!hasCameraPerm) return@LaunchedEffect
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val selector = if (frontCamera) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageCapture,
                    videoCapture
                )
            } catch (_: Exception) { }
        }, ContextCompat.getMainExecutor(context))
    }

    LaunchedEffect(flashOn) {
        imageCapture.flashMode = if (flashOn) {
            ImageCapture.FLASH_MODE_ON
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }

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
            val flashColor = if (flashOn) Color(0xFF00E676) else Color(0xFFFF5252)
            OutlinedButton(
                onClick = { flashOn = !flashOn },
                modifier = Modifier.weight(1f).height(56.dp),
                shape = RoundedCornerShape(0.dp),
                border = BorderStroke(2.dp, flashColor),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = flashColor.copy(alpha = 0.2f),
                    contentColor = flashColor
                )
            ) {
                Text(if (flashOn) "Flash ON" else "Flash OFF", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = flashColor, maxLines = 1)
            }
            OutlinedButton(
                onClick = { frontCamera = !frontCamera },
                modifier = Modifier.weight(1f).height(56.dp),
                shape = RoundedCornerShape(0.dp),
                border = BorderStroke(2.dp, Color.White)
            ) {
                Text(if (frontCamera) "Front" else "Back", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            color = Color(0xFF111111),
            border = BorderStroke(
                width = if (activeRecording != null) 4.dp else 2.dp,
                color = if (activeRecording != null) Color(0xFFFF5252) else Color.White
            ),
            shape = RoundedCornerShape(0.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (hasCameraPerm) {
                    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Camera permission needed", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }

                if (activeRecording != null) {
                    val mins = recordingSeconds / 60
                    val secs = recordingSeconds % 60
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        color = Color(0xFFD32F2F),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Text(
                            text = String.format(Locale.getDefault(), "● REC %02d:%02d", mins, secs),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                if (shutterFlash) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = 0.75f))
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = {
                    if (!hasCameraPerm) return@Button
                    val recording = activeRecording
                    if (recording != null) {
                        recording.stop()
                        activeRecording = null
                    } else {
                        val name = "VID_${System.currentTimeMillis()}.mp4"
                        val cv = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                        }
                        val output = MediaStoreOutputOptions.Builder(
                            context.contentResolver,
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        ).setContentValues(cv).build()
                        activeRecording = videoCapture.output
                            .prepareRecording(context, output)
                            .start(ContextCompat.getMainExecutor(context)) { event ->
                                if (event is VideoRecordEvent.Finalize) {
                                    Toast.makeText(context, "Video saved", Toast.LENGTH_SHORT).show()
                                }
                            }
                    }
                },
                modifier = Modifier.weight(1f).height(76.dp),
                shape = RoundedCornerShape(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
            ) {
                Text(
                    if (activeRecording != null) "STOP" else "VIDEO",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            Button(
                onClick = {
                    if (!hasCameraPerm) return@Button
                    shutterFlash = true
                    val name = "IMG_${System.currentTimeMillis()}.jpg"
                    val cv = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    }
                    val output = ImageCapture.OutputFileOptions.Builder(
                        context.contentResolver,
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        cv
                    ).build()
                    imageCapture.takePicture(
                        output,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                Toast.makeText(context, "Photo saved", Toast.LENGTH_SHORT).show()
                            }

                            override fun onError(exception: ImageCaptureException) {
                                Toast.makeText(context, "Photo failed", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                },
                modifier = Modifier.weight(1f).height(76.dp),
                shape = RoundedCornerShape(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2))
            ) {
                Text("PHOTO", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

private data class SmsEntry(
    val id: String,
    val address: String,
    val body: String,
    val timeLabel: String
)

@Composable
private fun MessagesScreen(
    onBack: () -> Unit,
    onOpenSms: () -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var selectedMessage by remember { mutableStateOf<SmsEntry?>(null) }
    val messages = remember(search) {
        loadSmsMessages(context).filter {
            search.isBlank() ||
                it.address.contains(search, ignoreCase = true) ||
                it.body.contains(search, ignoreCase = true)
        }
    }

    val currentMsg = selectedMessage
    if (currentMsg != null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { selectedMessage = null },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp),
                shape = RoundedCornerShape(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(26.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Back to Messages", fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                color = Color(0xFF121212),
                border = BorderStroke(2.dp, Color.White),
                shape = RoundedCornerShape(0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        currentMsg.address,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        currentMsg.timeLabel,
                        fontSize = 22.sp,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.3f))
                    Text(
                        currentMsg.body,
                        fontSize = 38.sp,
                        color = Color.White,
                        lineHeight = 46.sp
                    )
                }
            }
        }
        return
    }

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
                textStyle = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White),
                placeholder = { Text("Search Messages", fontSize = 22.sp) },
                trailingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(28.dp)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        if (messages.isEmpty()) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    "No messages found (or SMS permission not granted).",
                    fontSize = 18.sp,
                    color = Color.White
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedMessage = msg },
                        color = Color(0xFF121212),
                        border = BorderStroke(1.5.dp, Color.White),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    msg.address,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    msg.timeLabel,
                                    fontSize = 16.sp,
                                    color = Color.White.copy(alpha = 0.7f),
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                msg.body,
                                fontSize = 24.sp,
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AllAppsScreen(
    onBack: () -> Unit,
    onLaunchApp: (AppEntry) -> Unit
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf(AppCache.installedApps) }

    LaunchedEffect(Unit) {
        if (apps.isEmpty()) {
            apps = withContext(Dispatchers.IO) {
                AppCache.preloadAll(context.applicationContext)
            }
        }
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
            shape = RoundedCornerShape(0.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Back to Home", fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(apps, key = { it.packageName }, contentType = { "app" }) { app ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                        .clickable { onLaunchApp(app) },
                    shape = RoundedCornerShape(0.dp),
                    color = Color(0xFF121212),
                    border = BorderStroke(2.dp, Color.White)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (app.icon != null) {
                            androidx.compose.foundation.Image(
                                bitmap = app.icon,
                                contentDescription = app.label,
                                modifier = Modifier.size(40.dp)
                            )
                        } else {
                            Icon(
                                Icons.Default.Android,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = app.label,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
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

private fun isWifiConnected(context: Context): Boolean {
    return try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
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
        am.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            am.getStreamVolume(AudioManager.STREAM_RING) > 0
    } catch (_: Exception) {
        true
    }
}

private fun loadCallLogs(context: Context): List<CallLogEntry> {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG)
        != PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    val list = mutableListOf<CallLogEntry>()
    val timeOnlyFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    val dateOnlyFmt = SimpleDateFormat("dMMM", Locale.getDefault())
    val fullFmt = SimpleDateFormat("h:mm a, d MMM yyyy", Locale.getDefault())
    try {
        val cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(
                CallLog.Calls._ID,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE
            ),
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )
        cursor?.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: list.size.toString()
                val name = it.getString(1)?.takeIf { n -> n.isNotBlank() }
                val number = it.getString(2).orEmpty()
                val type = it.getInt(3)
                val dateMs = it.getLong(4)
                val dateObj = Date(dateMs)
                val typeLabel = when (type) {
                    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                    CallLog.Calls.MISSED_TYPE -> "Missed"
                    else -> "Incoming"
                }
                list.add(
                    CallLogEntry(
                        id = id,
                        displayName = name ?: number.ifBlank { "Unknown" },
                        number = number,
                        typeLabel = typeLabel,
                        timeOnly = timeOnlyFmt.format(dateObj),
                        dateOnly = dateOnlyFmt.format(dateObj),
                        fullDateTime = fullFmt.format(dateObj),
                        isMissed = type == CallLog.Calls.MISSED_TYPE
                    )
                )
            }
        }
    } catch (_: Exception) { }
    return list
}

private fun loadContacts(context: Context): List<ContactEntry> {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
        != PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    val list = mutableListOf<ContactEntry>()
    try {
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone._ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )
        cursor?.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val name = it.getString(1).orEmpty()
                val number = it.getString(2).orEmpty()
                if (name.isNotBlank() && number.isNotBlank()) {
                    list.add(ContactEntry(id, name, number))
                }
            }
        }
    } catch (_: Exception) { }
    return list
}

private fun loadSmsMessages(context: Context): List<SmsEntry> {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS)
        != PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    val list = mutableListOf<SmsEntry>()
    val timeFmt = SimpleDateFormat("h:mm a, MMM d", Locale.getDefault())
    try {
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE
            ),
            null,
            null,
            "${Telephony.Sms.DATE} DESC"
        )
        cursor?.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val address = it.getString(1).orEmpty().ifBlank { "Unknown" }
                val body = it.getString(2).orEmpty()
                val dateMs = it.getLong(3)
                list.add(
                    SmsEntry(
                        id = id,
                        address = address,
                        body = body,
                        timeLabel = timeFmt.format(Date(dateMs))
                    )
                )
            }
        }
    } catch (_: Exception) { }
    return list
}

private fun loadAppIconBitmap(context: Context, packageName: String): ImageBitmap? {
    return try {
        val drawable = context.packageManager.getApplicationIcon(packageName)
        drawable.toBitmap(width = 96, height = 96).asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private fun isNotificationServiceEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
    val cn = ComponentName(context, MomNotificationListener::class.java)
    return flat.contains(cn.flattenToString())
}
