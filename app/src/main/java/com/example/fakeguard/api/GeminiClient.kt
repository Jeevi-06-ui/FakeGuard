package com.example.fakeguard.api

import android.graphics.Bitmap
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GeminiClient(apiKey: String) {
    private val generativeModel = GenerativeModel(
        modelName = "gemini-1.5-flash",
        apiKey = apiKey
    )

    suspend fun analyzeFrame(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val prompt = "Analyze this image and tell me if it looks like an AI-generated deepfake video frame, a suspicious video, or a real video. Respond with exactly one of these labels: 'Real', 'Suspicious', or 'AI Generated'. Briefly explain why in the next line."
        
        val inputContent = content {
            image(bitmap)
            text(prompt)
        }

        try {
            val response = generativeModel.generateContent(inputContent)
            response.text ?: "Unknown"
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }
}
