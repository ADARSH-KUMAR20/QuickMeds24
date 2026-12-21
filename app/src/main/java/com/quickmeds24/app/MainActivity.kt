package com.quickmeds24.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.quickmeds24.app.theme.QuickMedsTheme
import com.quickmeds24.app.utils.NotificationHelper
import com.quickmeds24.app.viewmodel.QwikMedsViewModel
import com.quickmeds24.app.viewmodel.RiderTrackingViewModel

class MainActivity : ComponentActivity() {

    private val appViewModel: QwikMedsViewModel by viewModels()
    private val trackingViewModel: RiderTrackingViewModel by viewModels()

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* handled */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        NotificationHelper.initChannel(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // Attach lifecycle observer for automatic 5s active vs 30s-1min background throttling
        lifecycle.addObserver(trackingViewModel)

        // Only start tracking rider if an active order is actively ongoing (prevent infinite background loop when not ordered)
        if (appViewModel.hasActiveOrder.value && appViewModel.activeOrderId.value.isNotEmpty()) {
            trackingViewModel.startTracking(appViewModel.activeOrderId.value)
        }

        // Register system OS back button/gesture callback directly on Activity dispatcher
        // Ensures Android OS back button behaves 100% identical to the app's in-app back buttons
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val handled = appViewModel.handleBackPressed(
                    onExitApp = {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                )
                if (!handled) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        setContent {
            QuickMedsTheme {
                QwikMedsApp(
                    appViewModel = appViewModel,
                    trackingViewModel = trackingViewModel
                )
            }
        }
    }
}
