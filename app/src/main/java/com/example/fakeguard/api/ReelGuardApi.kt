package com.example.fakeguard.api

import okhttp3.MultipartBody
import retrofit2.Call
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

data class DetectionResponse(
    val label: String,
    val confidence: Double
)

interface ReelGuardApi {
    @Multipart
    @POST("analyze")
    fun analyzeFrame(
        @Part image: MultipartBody.Part
    ): Call<DetectionResponse>
}
