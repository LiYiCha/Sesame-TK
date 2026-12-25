package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.util.Log
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * 饿了么专有 HTTP 请求工具
 * 针对阿里/饿了么网关优化：短连接(Connection: close)防 Connection Reset、智能自动重试与完善日志
 */
object ElemeHttpUtil {
    private const val CONNECT_TIMEOUT = 8000
    private const val READ_TIMEOUT = 10000
    private const val MAX_RETRIES = 2

    data class HttpResult(
        val body: String?,
        val setCookies: List<String> = emptyList()
    )

    fun get(urlStr: String, cookie: String, extraHeaders: Map<String, String>? = null): String? {
        return executeWithRetry(urlStr, "GET", null, cookie, extraHeaders).body
    }

    fun post(urlStr: String, body: String, cookie: String, extraHeaders: Map<String, String>? = null): String? {
        return executeWithRetry(urlStr, "POST", body, cookie, extraHeaders).body
    }

    fun getWithCookies(urlStr: String, cookie: String, extraHeaders: Map<String, String>? = null): HttpResult {
        return executeWithRetry(urlStr, "GET", null, cookie, extraHeaders)
    }

    fun postWithCookies(urlStr: String, body: String, cookie: String, extraHeaders: Map<String, String>? = null): HttpResult {
        return executeWithRetry(urlStr, "POST", body, cookie, extraHeaders)
    }

    /**
     * 请求一次 HTTP 30x 重定向地址并返回 Location 头（不自动跟随跳转），用于解析外链授权参数。
     */
    fun getRedirectLocation(urlStr: String, extraHeaders: Map<String, String>? = null): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Connection", "close")
                setRequestProperty("User-Agent", extraHeaders?.get("User-Agent") ?: ElemeMtopUtil.getCurrentHttpUa())
                extraHeaders?.forEach { (k, v) ->
                    if (!k.equals("User-Agent", ignoreCase = true)) setRequestProperty(k, v)
                }
            }
            val code = conn.responseCode
            val location = conn.getHeaderField("Location") ?: conn.getHeaderField("location")
            if (code in 300..399 && !location.isNullOrBlank()) {
                location
            } else {
                Log.runtime("ElemeHttpUtil", "重定向解析未命中 30x: HTTP $code (URL: $urlStr)")
                null
            }
        } catch (t: Throwable) {
            Log.runtime("ElemeHttpUtil", "重定向解析异常 [${t.javaClass.simpleName}]: ${t.message} (URL: $urlStr)")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun executeWithRetry(
        urlStr: String,
        method: String,
        body: String?,
        cookie: String,
        extraHeaders: Map<String, String>?
    ): HttpResult {
        var attempts = 0
        var lastErrLog: String? = null
        while (attempts <= MAX_RETRIES) {
            val (result, needRetry, errDetail) = executeOnce(urlStr, method, body, cookie, extraHeaders)
            if (result.body != null || result.setCookies.isNotEmpty()) {
                return result
            }
            if (errDetail != null) lastErrLog = errDetail
            if (!needRetry || attempts >= MAX_RETRIES) {
                break
            }
            attempts++
            try {
                Thread.sleep(500L * attempts)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        if (lastErrLog != null) {
            Log.error("ElemeHttpUtil", lastErrLog)
            Log.other("饿了么", "❌ $lastErrLog")
        }
        return HttpResult(null)
    }

    private data class OnceResult(
        val http: HttpResult,
        val needRetry: Boolean,
        val errDetail: String? = null
    )

    private fun executeOnce(
        urlStr: String,
        method: String,
        body: String?,
        cookie: String,
        extraHeaders: Map<String, String>?
    ): OnceResult {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                instanceFollowRedirects = true
                useCaches = false
                // 关闭长连接，防止复用被阿里 CDN 主动断开的废弃 TCP 连接导致 Connection reset
                setRequestProperty("Connection", "close")
                val currentUa = extraHeaders?.get("User-Agent") ?: ElemeMtopUtil.getCurrentHttpUa()
                setRequestProperty("User-Agent", currentUa)
                setRequestProperty("Accept", "application/json, text/plain, */*")
                if (cookie.isNotEmpty()) {
                    setRequestProperty("Cookie", cookie)
                }
                setRequestProperty("Referer", "https://${ElemeAuth.APP_ID}.hybrid.alipay-eco.com/")
                extraHeaders?.forEach { (k, v) -> setRequestProperty(k, v) }
                if (body != null) {
                    doOutput = true
                    if (!extraHeaders.orEmpty().keys.any { it.equals("Content-Type", ignoreCase = true) }) {
                        setRequestProperty("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                    }
                    OutputStreamWriter(outputStream, StandardCharsets.UTF_8).use { it.write(body) }
                }
            }
            val code = conn.responseCode
            val setCookies = conn.headerFields["Set-Cookie"] ?: conn.headerFields["set-cookie"] ?: emptyList()
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() }
            if (code !in 200..299) {
                val detail = "$method HTTP 异常状态码: $code (URL: $urlStr), 完整响应: $resp"
                OnceResult(HttpResult(null, setCookies), code >= 500, detail)
            } else {
                OnceResult(HttpResult(resp, setCookies), false)
            }
        } catch (t: Throwable) {
            val errType = t.javaClass.simpleName
            val errMsg = t.message ?: errType
            val causeMsg = t.cause?.let { " | cause=${it.javaClass.simpleName}:${it.message}" }.orEmpty()
            val detail = "$method 网络请求异常 [$errType]: $errMsg$causeMsg (URL: $urlStr)"
            OnceResult(HttpResult(null), true, detail)
        } finally {
            conn?.disconnect()
        }
    }
}
