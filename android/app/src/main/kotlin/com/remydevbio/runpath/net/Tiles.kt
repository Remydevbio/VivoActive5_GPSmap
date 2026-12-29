package com.remydevbio.runpath.net

import java.util.concurrent.TimeUnit
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Downloads the map pictures for MapLibre. */
object Tiles {
    val client: OkHttpClient by lazy {
        // With the usual 10 s, names on the map stay away on a weak connection: their font files time out.
        OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 20 }).addInterceptor(::dropBlank).build()
    }

    /** Next to the French border IGN sends plain white pictures, about 1650 bytes. They would hide the world photo below. */
    private fun dropBlank(chain: Interceptor.Chain): Response {
        val r = chain.proceed(chain.request())
        if (r.code != 200 || !isBlank(r.request.url.host, r.body?.contentLength() ?: -1)) return r
        r.close()
        return r.newBuilder().code(404).message("Blank").body(ByteArray(0).toResponseBody()).build()
    }

    internal fun isBlank(host: String, bytes: Long) = host == "data.geopf.fr" && bytes in 0..1700
}
