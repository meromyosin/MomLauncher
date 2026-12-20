package com.momlauncher.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.momlauncher.app.data.FavoriteContact
import com.momlauncher.app.data.LauncherSettings
import com.momlauncher.app.data.LauncherStorage
import com.momlauncher.app.ui.theme.MomLauncherTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private enum class Screen {
    HOME, APPS, SETTINGS
}

private data class AppEntry(
    val label: String,
    val packageName: String
)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val callPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val storage = LauncherStorage(this)

        setContent {
            var settings by remember { mutableStateOf(storage.getSettings()) }
            var contacts by remember { mutableStateOf(storage.getContacts()) }
            var currentScreen by remember { mutableStateOf(Screen.HOME) }
            var showAddDialog by remember { mutableStateOf(false) }

            fun speak(text: String) {
                if (settings.speakOnTap && ttsReady) {
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
                }
            }

            MomLauncherTheme(highContrastDark = settings.highContrastDark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    BackHandler(enabled = currentScreen != Screen.HOME) {
                        currentScreen = Screen.HOME
                    }

                    when (currentScreen) {
                        Screen.HOME -> HomeScreen(
                            contacts = contacts,
                            textScale = settings.textScale,
                            onCall = { contact ->
                                speak("Calling ${contact.name}")
                                makeCall(contact.phone)
                            },
                            onMessage = { contact ->
                                speak("Messaging ${contact.name}")
                                sendMessage(contact.phone)
                            },
                            onDeleteContact = { contact ->
                                contacts = contacts.filterNot { it.id == contact.id }
                                storage.saveContacts(contacts)
                            },
                            onAddContactClick = {
                                speak("Add contact")
                                showAddDialog = true
                            },
                            onOpenApps = {
                                speak("All apps")
                                currentScreen = Screen.APPS
                            },
                            onOpenSettings = {
                                speak("Settings")
                                currentScreen = Screen.SETTINGS
                            }
                        )

                        Screen.APPS -> AppsScreen(
                            textScale = settings.textScale,
                            onBack = { currentScreen = Screen.HOME },
                            onLaunchApp = { app ->
                                speak("Opening ${app.label}")
                                val launchIntent = packageManager.getLaunchIntentForPackage(app.packageName)
                                if (launchIntent != null) {
                                    startActivity(launchIntent)
                                }
                            }
                        )

                        Screen.SETTINGS -> SettingsScreen(
                            settings = settings,
                            onUpdate = { updated ->
                                settings = updated
                                storage.saveSettings(updated)
                            },
                            onBack = { currentScreen = Screen.HOME }
                        )
                    }

                    if (showAddDialog) {
                        AddContactDialog(
                            textScale = settings.textScale,
                            onDismiss = { showAddDialog = false },
                            onAdd = { name, phone ->
                                val newContact = FavoriteContact(
                                    id = UUID.randomUUID().toString(),
                                    name = name.trim(),
                                    phone = phone.trim()
                                )
                                contacts = contacts + newContact
                                storage.saveContacts(contacts)
                                showAddDialog = false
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

    private fun makeCall(phone: String) {
        val uri = Uri.parse("tel:$phone")
        val hasPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            startActivity(Intent(Intent.ACTION_CALL, uri))
        } else {
            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
            startActivity(Intent(Intent.ACTION_DIAL, uri))
        }
    }

    private fun sendMessage(phone: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))
        startActivity(intent)
    }
}

@Composable
private fun HomeScreen(
    contacts: List<FavoriteContact>,
    textScale: Float,
    onCall: (FavoriteContact) -> Unit,
    onMessage: (FavoriteContact) -> Unit,
    onDeleteContact: (FavoriteContact) -> Unit,
    onAddContactClick: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(15_000L)
        }
    }

    val timeText = remember(now) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
    }
    val dateText = remember(now) {
        SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(now)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Clock & Date Header
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = timeText,
                    fontSize = (38 * textScale).sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = dateText,
                    fontSize = (20 * textScale).sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Top Action Row: All Apps & Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onOpenApps,
                modifier = Modifier
                    .weight(1f)
                    .height(68.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Apps", fontSize = (20 * textScale).sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .weight(1f)
                    .height(68.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Settings", fontSize = (20 * textScale).sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Family & Contacts",
                fontSize = (22 * textScale).sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            FilledTonalButton(
                onClick = onAddContactClick,
                modifier = Modifier.height(52.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Contact")
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add", fontSize = (18 * textScale).sp, fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (contacts.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Text(
                    text = "Tap 'Add' above to add Mom's favorite people for 1-tap calling and messaging.",
                    fontSize = (18 * textScale).sp,
                    modifier = Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(contacts, key = { it.id }) { contact ->
                    ContactCard(
                        contact = contact,
                        textScale = textScale,
                        onCall = { onCall(contact) },
                        onMessage = { onMessage(contact) },
                        onDelete = { onDeleteContact(contact) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactCard(
    contact: FavoriteContact,
    textScale: Float,
    onCall: () -> Unit,
    onMessage: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = contact.name,
                    fontSize = (24 * textScale).sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Remove ${contact.name}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onCall,
                    modifier = Modifier
                        .weight(1f)
                        .height(64.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(26.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("CALL", fontSize = (20 * textScale).sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onMessage,
                    modifier = Modifier
                        .weight(1f)
                        .height(64.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Message, contentDescription = null, modifier = Modifier.size(26.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("TEXT", fontSize = (20 * textScale).sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun AppsScreen(
    textScale: Float,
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
            .padding(16.dp)
    ) {
        Button(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Back to Home", fontSize = (22 * textScale).sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(apps, key = { it.packageName }) { app ->
                OutlinedButton(
                    onClick = { onLaunchApp(app) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Text(
                        text = app.label,
                        fontSize = (22 * textScale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    settings: LauncherSettings,
    onUpdate: (LauncherSettings) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Button(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Back to Home", fontSize = (22 * settings.textScale).sp, fontWeight = FontWeight.Bold)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Dark High Contrast",
                    fontSize = (20 * settings.textScale).sp,
                    fontWeight = FontWeight.Bold
                )
                Switch(
                    checked = settings.highContrastDark,
                    onCheckedChange = { onUpdate(settings.copy(highContrastDark = it)) }
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Speak on Tap",
                    fontSize = (20 * settings.textScale).sp,
                    fontWeight = FontWeight.Bold
                )
                Switch(
                    checked = settings.speakOnTap,
                    onCheckedChange = { onUpdate(settings.copy(speakOnTap = it)) }
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Text Size",
                    fontSize = (20 * settings.textScale).sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Normal" to 1.0f, "Large" to 1.25f, "XL" to 1.5f).forEach { (label, scale) ->
                        Button(
                            onClick = { onUpdate(settings.copy(textScale = scale)) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(label, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddContactDialog(
    textScale: Float,
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Add Favorite Contact", fontSize = (22 * textScale).sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (e.g. Son)") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank() && phone.isNotBlank()) {
                        onAdd(name, phone)
                    }
                }
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
