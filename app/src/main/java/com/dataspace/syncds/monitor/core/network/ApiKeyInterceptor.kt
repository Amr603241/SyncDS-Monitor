package com.dataspace.syncds.monitor.core.network

import okhttp3.Interceptor
import okhttp3.Response

class ApiKeyInterceptor(
    private val apiKeyProvider: () -> String?,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val reqBuilder = chain.request().newBuilder()
        val key = apiKeyProvider()?.trim()
        if (!key.isNullOrEmpty()) {
            reqBuilder.header("X-API-Key", key)
        }
        return chain.proceed(reqBuilder.build())
    }
}
