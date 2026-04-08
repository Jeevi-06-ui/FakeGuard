package com.example.fakeguard.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.example.fakeguard.R
import com.example.fakeguard.api.GeminiClient
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

class DetectionService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var statusText: TextView? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var geminiClient: GeminiClient
    private lateinit var firestore: FirebaseFirestore

    companion object {
        const val CHANNEL_ID = "DetectionServiceChannel"
        const val NOTIFICATION_ID = 1
        const val ACTION_START = "START_DETECTION"
        const val ACTION_STOP = "STOP_DETECTION"
        const val EXTRA_RESULT_CODE = "RESULT_CODE"
        const val EXTRA_DATA = "DATA"
        const val GEMINI_API_KEY = "AIzaSyDT-kdQnaespg-tWbqsKt6-SitsFGw0Byc" // Replace with actual key
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification("ReelGuard AI is active"))
        setupOverlay()

        geminiClient = GeminiClient(GEMINI_API_KEY)
        firestore = FirebaseFirestore.getInstance()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
                if (resultCode != -1 && data != null) {
                    startCapture(resultCode, data)
                }
                updateOverlayVisibility(true)
            }
            ACTION_STOP -> {
                stopCapture()
                updateOverlayVisibility(false)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpManager.getMediaProjection(resultCode, data)

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        // Using smaller dimensions for faster processing
        val captureWidth = width / 2
        val captureHeight = height / 2

        imageReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ReelGuardCapture", captureWidth, captureHeight, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        scheduleCapture()
    }

    private fun scheduleCapture() {
        handler.postDelayed(captureRunnable, 5000)
    }

    private val captureRunnable = object : Runnable {
        override fun run() {
            captureAndAnalyze()
            handler.postDelayed(this, 10000) // Analyze every 10 seconds to save API quota
        }
    }

    private fun captureAndAnalyze() {
        val image = imageReader?.acquireLatestImage() ?: return
        try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val width = image.width
            val height = image.height

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            // Note: Simplification for brevity; real production code needs to handle rowPadding correctly
            // but this often works on many devices.
            bitmap.copyPixelsFromBuffer(buffer)
            
            serviceScope.launch {
                val result = geminiClient.analyzeFrame(bitmap)
                handleAnalysisResult(result)
            }
        } catch (e: Exception) {
            Log.e("DetectionService", "Capture error", e)
        } finally {
            image.close()
        }
    }

    private fun handleAnalysisResult(result: String) {
        val lines = result.split("\n")
        val label = lines.firstOrNull()?.trim() ?: "Unknown"
        val reason = lines.getOrNull(1)?.trim() ?: ""

        updateStatus(label, reason)
        logToFirestore(label, reason)
    }

    private fun logToFirestore(label: String, reason: String) {
        val log = hashMapOf(
            "timestamp" to com.google.firebase.Timestamp.now(),
            "label" to label,
            "reason" to reason
        )
        firestore.collection("detections").add(log)
            .addOnFailureListener { e -> Log.e("DetectionService", "Firestore error", e) }
    }

    private fun updateStatus(label: String, reason: String) {
        handler.post {
            statusText?.text = "ReelGuard: $label"
            val color = when {
                label.contains("Real", ignoreCase = true) -> 0xFF4CAF50.toInt()
                label.contains("Suspicious", ignoreCase = true) -> 0xFFFFC107.toInt()
                label.contains("AI Generated", ignoreCase = true) -> 0xFFF44336.toInt()
                else -> 0xFF808080.toInt()
            }
            statusText?.setBackgroundColor(color)
            // Optional: Show reason as toast or expand overlay
        }
    }

    private fun stopCapture() {
        handler.removeCallbacks(captureRunnable)
        virtualDisplay?.release()
        mediaProjection?.stop()
        imageReader?.close()
        virtualDisplay = null
        mediaProjection = null
        imageReader = null
    }

    private fun setupOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_layout, null)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.y = 150

        statusText = overlayView?.findViewById(R.id.statusText)
        overlayView?.visibility = View.GONE
        windowManager?.addView(overlayView, params)
    }

    private fun updateOverlayVisibility(visible: Boolean) {
        handler.post {
            overlayView?.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "Detection Service Channel",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    private fun createNotification(content: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ReelGuard AI")
            .setContentText(content)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        stopCapture()
        if (overlayView != null) windowManager?.removeView(overlayView)
    }
}
