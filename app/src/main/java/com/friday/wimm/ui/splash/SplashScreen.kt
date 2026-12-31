package com.friday.wimm.ui.splash

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.friday.wimm.R
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(onFinish: () -> Unit) {
    // Logo 缩放淡入
    var logoVisible by remember { mutableStateOf(false) }
    val logoAlpha by animateFloatAsState(
        targetValue = if (logoVisible) 1f else 0f,
        animationSpec = tween(240, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "logoAlpha"
    )
    val logoScale by animateFloatAsState(
        targetValue = if (logoVisible) 1f else 0.85f,
        animationSpec = tween(240, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "logoScale"
    )

    // 作者署名 浮现
    var authorVisible by remember { mutableStateOf(false) }
    val authorAlpha by animateFloatAsState(
        targetValue = if (authorVisible) 1f else 0f,
        animationSpec = tween(200, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "authorAlpha"
    )
    val authorOffset by animateFloatAsState(
        targetValue = if (authorVisible) 0f else 12f,
        animationSpec = tween(200, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "authorOffset"
    )

    // 淡出
    var fadeOut by remember { mutableStateOf(false) }
    val exitAlpha by animateFloatAsState(
        targetValue = if (fadeOut) 0f else 1f,
        animationSpec = tween(150, easing = CubicBezierEasing(0.7f, 0f, 0.84f, 1f)),
        label = "exitAlpha"
    )

    // 动画时序
    LaunchedEffect(Unit) {
        logoVisible = true
        delay(60)
        authorVisible = true
        delay(220)
        fadeOut = true
        delay(150)
        onFinish()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
            .alpha(exitAlpha)
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        // Logo 居中偏上
        Image(
            painter = painterResource(id = R.drawable.start_wally),
            contentDescription = "Logo",
            modifier = Modifier
                .size(180.dp)
                .align(Alignment.Center)
                .alpha(logoAlpha)
                .scale(logoScale)
        )

        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.offset(y = 116.dp).alpha(logoAlpha)
        )

        // 作者署名 底部
        Text(
            text = "by " + stringResource(R.string.app_author),
            fontSize = 11.sp,
            fontWeight = FontWeight(300),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 2.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 64.dp)
                .alpha(authorAlpha)
                .offset(y = authorOffset.dp)
        )
    }
}
