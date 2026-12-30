package com.snapxtools.apk

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.snapxtools.apk.ui.SnapXtoolsNavHost
import com.snapxtools.apk.ui.theme.SnapXtoolsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SnapXtoolsTheme {
                SnapXtoolsNavHost()
            }
        }
    }
}
