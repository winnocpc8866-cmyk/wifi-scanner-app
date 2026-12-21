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

    val perms = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }.toTypedArray()
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.scan()
        vm.startMonitoring()
    }
    LaunchedEffect(Unit) {
        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!ok) launcher.launch(perms)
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
                    else -> IspScreen(vm)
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
