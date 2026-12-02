package com.restoqr.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.restoqr.app.ui.AppNavHost
import com.restoqr.app.ui.theme.RestoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RestoTheme {
                // NavHost also handles restoqr://table/... deep links from this activity's intent.
                AppNavHost()
            }
        }
    }
}
