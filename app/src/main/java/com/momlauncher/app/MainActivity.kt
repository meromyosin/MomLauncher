package com.momlauncher.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var torchOn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Fullscreen (no status bar) as shown in the homepage sketch
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        tts = TextToSpeech(this, this)

        setContent {
            var currentScreen by remember { mutableStateOf(Screen.HOME) }
            var flashlightEnabled by remember { mutableStateOf(false) }

            MomLauncherTheme(highContrastDark = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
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
                            onOpenWifi = { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                            onOpenData = { startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) },
                            onOpenAirplane = { startActivity(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) },
                            onOpenBluetooth = { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                            onOpenSound = { startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) },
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
    onOpenWifi: () -> Unit,
    onOpenData: () -> Unit,
    onOpenAirplane: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onOpenSound: () -> Unit,
    onOpenPhone: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenMessages: () -> Unit,
    onOpenAllApps: () -> Unit,
    onLaunchPackage: (String) -> Unit
) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    var batteryPct by remember { mutableStateOf(getBatteryPercent(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            batteryPct = getBatteryPercent(context)
            delay(15_000L)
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Top Status Bar: Time | Battery | SIMs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier.weight(1.2f).fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = timeText,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Surface(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.BatteryFull, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("$batteryPct%", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }

            Surface(
                modifier = Modifier.weight(1.1f).fillMaxHeight(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("SIM 1", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("SIM 2", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 2. Quick Toggles Row (6 icons)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickToggleButton(Icons.Default.Wifi, "Wi-Fi", false, onOpenWifi, Modifier.weight(1f))
            QuickToggleButton(Icons.Default.SwapVert, "Data", false, onOpenData, Modifier.weight(1f))
            QuickToggleButton(Icons.Default.AirplanemodeActive, "Flight", false, onOpenAirplane, Modifier.weight(1f))
            QuickToggleButton(Icons.Default.Bluetooth, "BT", false, onOpenBluetooth, Modifier.weight(1f))
            QuickToggleButton(Icons.Default.FlashlightOn, "Torch", flashlightEnabled, onToggleFlashlight, Modifier.weight(1f))
            QuickToggleButton(Icons.Default.VolumeUp, "Sound", false, onOpenSound, Modifier.weight(1f))
        }

        // 3. Notifications Box (3 rows)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("• Notification 1", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f))
                Text("• Notification 2", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f))
                Text("• Notification 3", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 4. 3x3 App Grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tiles) { tile ->
                OutlinedButton(
                    onClick = tile.onClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(86.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(6.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(tile.icon, contentDescription = tile.label, modifier = Modifier.size(30.dp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tile.label,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 5. ALL APPS Button
        Button(
            onClick = onOpenAllApps,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("ALL APPS", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun QuickToggleButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(54.dp)
            .clickable(onClick = onClick),
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        shape = RoundedCornerShape(10.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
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
    var tab by remember { mutableStateOf(0) } // 0 = Log, 1 = Keypad, 2 = Contact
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
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", modifier = Modifier.size(30.dp))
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
                    CallLogRow("Incoming Call", "1", Color(0xFF00E5FF))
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
                        color = MaterialTheme.colorScheme.primary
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
                                    modifier = Modifier.weight(1f).height(62.dp)
                                ) {
                                    Text(digit, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { if (keypadInput.isNotBlank()) onDial(keypadInput) },
                        modifier = Modifier.fillMaxWidth().height(62.dp)
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("CALL", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Contacts", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Tap Keypad to dial any number directly.", fontSize = 18.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Bottom 3-tab bar: Log | KEYPAD | CONTACT
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { tab = 0 },
                modifier = Modifier.weight(1f).height(64.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
                )
            ) {
                Text("Log", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { tab = 1 },
                modifier = Modifier.weight(1f).height(64.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
                )
            ) {
                Text("KEYPAD", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { tab = 2 },
                modifier = Modifier.weight(1f).height(64.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (tab == 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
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
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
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
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", modifier = Modifier.size(30.dp))
            }
            OutlinedButton(
                onClick = { flashOn = !flashOn },
                modifier = Modifier.weight(1f).height(56.dp)
            ) {
                Text(if (flashOn) "Flash ON" else "Flash OFF", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { frontCamera = !frontCamera },
                modifier = Modifier.weight(1f).height(56.dp)
            ) {
                Text(if (frontCamera) "Front" else "Back", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            color = Color(0xFF111111),
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            shape = RoundedCornerShape(16.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("Viewfinder", fontSize = 28.sp, fontWeight = FontWeight.Bold)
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
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", modifier = Modifier.size(30.dp))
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
            modifier = Modifier.fillMaxWidth().height(64.dp)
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
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(26.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Back to Home", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 2-column grid of [Icon | App Name] as shown in the All Apps sketch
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
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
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

private fun getBatteryPercent(context: Context): Int {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    return if (level >= 0 && scale > 0) (level * 100) / scale else 100
}
