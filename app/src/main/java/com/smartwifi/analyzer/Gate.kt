package com.smartwifi.analyzer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.security.MessageDigest

private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

// SHA-256 of the fixed credentials (checked on the device only)
private val USER_HASH = sha("admin")
private val PASS_HASH = sha("arzone@8855@")

@Composable
fun SplashScreen(onDone: () -> Unit) {
    val scale = remember { Animatable(0.55f) }
    val alpha = remember { Animatable(0f) }
    val pulse = rememberInfiniteTransition(label = "p").animateFloat(
        0.6f, 1.25f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "pulse"
    )
    LaunchedEffect(Unit) {
        alpha.animateTo(1f, tween(600))
        scale.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        delay(1300)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
        // glow highlight behind the logo
        Canvas(Modifier.size(340.dp).scale(pulse.value).alpha(0.55f * alpha.value)) {
            drawCircle(
                Brush.radialGradient(listOf(Blue.copy(alpha = 0.55f), Accent.copy(alpha = 0.22f), Color.Transparent)),
                radius = size.minDimension / 2
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.alpha(alpha.value).scale(scale.value)) {
            Image(
                painterResource(R.drawable.ar_logo), "AR ZONE",
                Modifier.width(250.dp).clip(RoundedCornerShape(28.dp)).background(Color.White).padding(12.dp),
                contentScale = ContentScale.Fit
            )
            Spacer(Modifier.height(18.dp))
            Text("AR Analizer", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
            Text("Smart network analyzer", fontSize = 13.sp, color = Muted)
        }
    }
}

@Composable
fun LoginScreen(onSuccess: () -> Unit) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var fails by remember { mutableIntStateOf(0) }
    var lockLeft by remember { mutableIntStateOf(0) }

    LaunchedEffect(lockLeft) {
        if (lockLeft > 0) { delay(1000); lockLeft -= 1 }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Box(
            Modifier.fillMaxWidth().height(300.dp)
                .background(Brush.verticalGradient(listOf(Blue.copy(alpha = 0.28f), Color.Transparent)))
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Spacer(Modifier.height(24.dp))
            Image(
                painterResource(R.drawable.ar_logo), "AR ZONE",
                Modifier.width(210.dp).clip(RoundedCornerShape(24.dp)).background(Color.White).padding(10.dp),
                contentScale = ContentScale.Fit
            )
            Spacer(Modifier.height(22.dp))
            Text("Welcome back", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
            Text("Login করে AR Analizer ব্যবহার করুন", fontSize = 13.sp, color = Muted)
            Spacer(Modifier.height(22.dp))
            Panel {
                OutlinedTextField(
                    user, { user = it; err = null }, singleLine = true, label = { Text("Username") },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    pass, { pass = it; err = null }, singleLine = true, label = { Text("Password") },
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        Text(if (show) "HIDE" else "SHOW", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Blue,
                            modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { show = !show }.padding(8.dp))
                    },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                )
                err?.let { Text(it, color = Red, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                Spacer(Modifier.height(16.dp))
                BigButton(if (lockLeft > 0) "Wait ${lockLeft}s" else "Login", enabled = lockLeft == 0) {
                    if (sha(user.trim()) == USER_HASH && sha(pass) == PASS_HASH) {
                        onSuccess()
                    } else {
                        fails += 1
                        err = "Username বা Password ভুল"
                        if (fails >= 5) { lockLeft = 30; fails = 0; err = "অনেকবার ভুল — ৩০ সেকেন্ড অপেক্ষা করুন" }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("AR ZONE · Connect • Manage • Grow", fontSize = 12.sp, color = Muted)
        }
    }
}
