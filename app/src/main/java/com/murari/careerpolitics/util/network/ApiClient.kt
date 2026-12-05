package com.murari.careerpolitics.util.network

import android.webkit.CookieManager
import com.murari.careerpolitics.config.AppConfig
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Lightweight HTTP client backed by OkHttp.
 *
 * All methods are **blocking** — call them from a coroutine on [Dispatchers.IO].
 * OkHttp provides connection pooling, transparent gzip, and automatic retries.
 */
object ApiClient {

    private const val DEFAULT_CONNECT_TIMEOUT = 10_000L
    private const val DEFAULT_READ_TIMEOUT = 10_000L
    private const val UPLOAD_TIMEOUT_MS = 60_000L

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val sharedClient = OkHttpClient.Builder()
        .connectTimeout(DEFAULT_CONNECT_TIMEOUT, TimeUnit.MILLISECONDS)
        .readTimeout(DEFAULT_READ_TIMEOUT, TimeUnit.MILLISECONDS)
        .cookieJar(WebViewCookieJar)
        // The app's own user agent (like its WebView), not OkHttp's: the server's rate limits, logs and app checks
        // see the app. A request may still set its own.
        .addInterceptor { chain ->
            val request = chain.request()
            chain.proceed(
                if (request.header("User-Agent") != null) request
                else request.newBuilder().header("User-Agent", AppConfig.userAgent).build()
            )
        }
        .build()

    /**
     * Shares cookies with the WebView: native requests go out signed in as the web user, and
     * cookies the server sets on them (e.g. a refreshed session) reach the WebView too.
     * Cookies are scoped per URL by CookieManager, so nothing leaks to other hosts.
     */
    private object WebViewCookieJar : CookieJar {
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val header = CookieManager.getInstance().getCookie(url.toString()) ?: return emptyList()
            return header.split(';').mapNotNull { Cookie.parse(url, it.trim()) }
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val cookieManager = CookieManager.getInstance()
            cookies.forEach { cookieManager.setCookie(url.toString(), it.toString()) }
            cookieManager.flush()
        }
    }

    data class Response(
        val code: Int,
        val body: String,
        /** Raw `Set-Cookie` header values, e.g. to copy a session into the WebView. */
        val setCookies: List<String> = emptyList(),
        /** The response's `ETag`, for a conditional GET next time (`If-None-Match`: 304 when unchanged). */
        val etag: String? = null
    ) {
        val isSuccess: Boolean get() = code in 200..299
        val isNotModified: Boolean get() = code == 304
    }

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap()
    ): Response = execute("GET", url, null, null, headers, DEFAULT_CONNECT_TIMEOUT.toInt(), DEFAULT_READ_TIMEOUT.toInt())

    /** `multipart/form-data` POST with one file part (e.g. `image[]` to `/image_uploads`). */
    fun postMultipart(
        url: String,
        fields: Map<String, String>,
        fileField: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        headers: Map<String, String> = emptyMap()
    ): Response {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .apply {
                fields.forEach { (name, value) -> addFormDataPart(name, value) }
                addFormDataPart(fileField, fileName, bytes.toRequestBody(mimeType.toMediaType()))
            }
            .build()

        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("Accept", "application/json")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()

        // Uploads can take longer than the default 10 s read timeout on slow networks
        val client = sharedClient.newBuilder()
            .writeTimeout(UPLOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(UPLOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
        client.newCall(request).execute().use { response ->
            return Response(response.code, response.body.string(), response.headers("Set-Cookie"))
        }
    }

    fun post(
        url: String,
        body: JSONObject,
        cookies: String? = null,
        headers: Map<String, String> = emptyMap(),
        connectTimeout: Int = DEFAULT_CONNECT_TIMEOUT.toInt(),
        readTimeout: Int = DEFAULT_READ_TIMEOUT.toInt()
    ): Response = execute("POST", url, body, cookies, headers, connectTimeout, readTimeout)

    fun delete(
        url: String,
        body: JSONObject? = null,
        cookies: String? = null,
        headers: Map<String, String> = emptyMap(),
        connectTimeout: Int = DEFAULT_CONNECT_TIMEOUT.toInt(),
        readTimeout: Int = DEFAULT_READ_TIMEOUT.toInt()
    ): Response = execute("DELETE", url, body, cookies, headers, connectTimeout, readTimeout)

    // ------------------------------------------------------------------
    // Internal
    // ------------------------------------------------------------------

    private fun execute(
        method: String,
        url: String,
        body: JSONObject?,
        cookies: String?,
        headers: Map<String, String>,
        connectTimeout: Int,
        readTimeout: Int
    ): Response {
        val requestBody = body?.toString()?.toRequestBody(JSON_MEDIA_TYPE)

        val request = Request.Builder()
            .url(url)
            .method(method, requestBody)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .apply {
                cookies?.let { header("Cookie", it) }
                headers.forEach { (k, v) -> header(k, v) }
            }
            .build()

        val client = if (connectTimeout.toLong() != DEFAULT_CONNECT_TIMEOUT ||
            readTimeout.toLong() != DEFAULT_READ_TIMEOUT
        ) {
            sharedClient.newBuilder()
                .connectTimeout(connectTimeout.toLong(), TimeUnit.MILLISECONDS)
                .readTimeout(readTimeout.toLong(), TimeUnit.MILLISECONDS)
                .build()
        } else {
            sharedClient
        }

        client.newCall(request).execute().use { response ->
            return Response(response.code, response.body.string(), response.headers("Set-Cookie"), response.header("ETag"))
        }
    }
}
