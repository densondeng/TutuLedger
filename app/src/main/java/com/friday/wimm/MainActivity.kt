package com.friday.wimm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.setValue
import com.friday.wimm.ui.navigation.AppNavigation
import com.friday.wimm.ui.splash.SplashScreen
import com.friday.wimm.ui.theme.WhereIsMyMoneyTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WhereIsMyMoneyTheme {
                var showSplash by rememberSaveable { mutableStateOf(savedInstanceState == null) }
                Box {
                    AppNavigation()
                    if (showSplash) SplashScreen(onFinish = { showSplash = false })
                }
            }
        }
    }
}
