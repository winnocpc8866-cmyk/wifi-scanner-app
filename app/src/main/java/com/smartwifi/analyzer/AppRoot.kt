package com.smartwifi.analyzer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable
fun AppRoot(vm: AppViewModel) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var showReport by remember { mutableStateOf(false) }
    var showFast by remember { mutableStateOf(false) }
    var webTitle by remember { mutableStateOf("Fast.com") }
    var webUrl by remember { mutableStateOf("https://fast.com/") }
    var showCache by remember { mutableStateOf(false) }

    var authed by rememberSaveable {
        mutableStateOf(ctx.getSharedPreferences("smartwifi", android.content.Context.MODE_PRIVATE).getBoolean("authed", false))
    }
    var splashDone by rememberSaveable { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    val perms = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        tick++
        vm.scan()
        vm.startMonitoring()
    }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    LaunchedEffect(Unit) {
        val missing = perms.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val ob = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(ob)
        onDispose { owner.lifecycle.removeObserver(ob) }
    }

    if (!splashDone || !authed) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Ink) {
            if (!splashDone) SplashScreen { splashDone = true } else LoginScreen {
                ctx.getSharedPreferences("smartwifi", android.content.Context.MODE_PRIVATE).edit().putBoolean("authed", true).apply()
                authed = true
            }
        }
        return
    }

    // GPS / Bluetooth switches
    val gpsOn = remember(tick) {
        try { androidx.core.location.LocationManagerCompat.isLocationEnabled(ctx.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager) } catch (e: Exception) { true }
    }
    val btOn = remember(tick) {
        try {
            val a = (ctx.getSystemService(android.content.Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
            a == null || a.isEnabled
        } catch (e: Exception) { true }
    }
    val permsMissing = remember(tick) { perms.any { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED } }
    var dismissedSetup by rememberSaveable { mutableStateOf(false) }
    if (!dismissedSetup && (!gpsOn || !btOn || permsMissing)) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { dismissedSetup = true },
            title = { Text("Access চালু করুন") },
            text = {
                Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    Text("সঠিকভাবে Wi-Fi স্ক্যান ও নেটওয়ার্ক টেস্টের জন্য নিচেরগুলো দরকার:")
                    if (permsMissing) Text("• Location / Bluetooth / Nearby devices permission")
                    if (!gpsOn) Text("• GPS (Location) বন্ধ আছে")
                    if (!btOn) Text("• Bluetooth বন্ধ আছে")
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    when {
                        permsMissing -> {
                            val missing = perms.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
                            val canAsk = missing.isNotEmpty()
                            if (canAsk) launcher.launch(missing.toTypedArray())
                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + ctx.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        !gpsOn -> ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        !btOn -> btLauncher.launch(android.content.Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    }
                }) { Text(if (permsMissing) "Permission" else if (!gpsOn) "GPS চালু করুন" else "Bluetooth চালু করুন") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { dismissedSetup = true }) { Text("পরে") } }
        )
    }

    BackHandler(enabled = showReport || showFast || showCache) {
        showCache = false
        showReport = false
        showFast = false
    }

    androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Ink) {
    Box(Modifier.fillMaxSize().background(Bg)) {
        Box(Modifier.fillMaxSize().padding(bottom = 84.dp)) {
            if (showCache) {
                CacheScreen(vm, onBack = { showCache = false })
            } else if (showFast) {
                FastScreen(vm, webTitle, webUrl, onBack = { showFast = false })
            } else if (showReport) {
                ReportScreen(vm, onBack = { showReport = false })
            } else {
                when (tab) {
                    0 -> HomeScreen(vm, onOpenReport = { showReport = true }, onOpenFast = { t, u -> webTitle = t; webUrl = u; showFast = true }, onOpenCache = { showCache = true })
                    1 -> WifiScreen(vm)
                    2 -> NearbyScreen(vm)
                    3 -> TrackerScreen(vm)
                    else -> IspScreen(vm, onLogout = {
                        ctx.getSharedPreferences("smartwifi", android.content.Context.MODE_PRIVATE).edit().putBoolean("authed", false).apply()
                        CaptureService.stop(ctx)
                        tab = 0
                        authed = false
                    })
                }
            }
        }
        FloatingNav(
            sel = tab,
            onSel = { tab = it; showReport = false; showFast = false; showCache = false },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
    }
}
