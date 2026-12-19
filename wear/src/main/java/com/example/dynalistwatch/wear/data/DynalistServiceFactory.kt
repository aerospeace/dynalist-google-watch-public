package com.example.dynalistwatch.wear.data

import android.content.Context
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.create
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory

object DynalistServiceFactory {
    @Volatile private var sharedRepository: InboxRepository? = null

    fun repository(context: Context): InboxRepository = sharedRepository ?: synchronized(this) {
        sharedRepository ?: InboxRepository(createApi(), InboxCacheStore(context.applicationContext))
            .also { sharedRepository = it }
    }

    fun createApi(): DynalistApi {
        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            })
            .build()

        return Retrofit.Builder()
            // Every endpoint uses Retrofit's @Url with the user-configured HTTPS origin.
            .baseUrl("https://localhost/")
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create()
    }
}
