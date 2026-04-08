package com.example.fakeguard.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent

class AppAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val packageName = event.packageName?.toString()
            Log.d("AppAccessibilityService", "Package changed: $packageName")
            
            val isReelsOrShorts = when (packageName) {
                "com.google.android.youtube" -> true // Simplified: any YouTube activity for now
                "com.instagram.android" -> true
                else -> false
            }

            val intent = Intent(this, DetectionService::class.java).apply {
                action = if (isReelsOrShorts) "START_DETECTION" else "STOP_DETECTION"
            }
            startForegroundService(intent)
        }
    }

    override fun onInterrupt() {
        // No-op
    }
}
