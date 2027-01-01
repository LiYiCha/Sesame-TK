package fansirsqi.xposed.sesame.task.otherTask2.eleme

/**
 * 纯无状态 Cookie 读取、更新与 Set-Cookie 键值解析工具。
 */
internal object ElemeCookieHelper {

    fun extractCookieValue(cookie: String, name: String): String {
        if (cookie.isEmpty()) return ""
        return cookie.split(";")
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter("=")
            ?.trim()
            .orEmpty()
    }

    fun upsertCookie(cookie: String, name: String, value: String): String {
        if (value.isEmpty()) return cookie
        val parts = cookie.split(";").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        val idx = parts.indexOfFirst { it.substringBefore("=").trim() == name }
        if (idx >= 0) {
            parts[idx] = "$name=$value"
        } else {
            parts.add("$name=$value")
        }
        return parts.joinToString("; ")
    }

    fun parseSetCookiePair(setCookieLine: String): Pair<String, String>? {
        val pair = setCookieLine.substringBefore(";").trim()
        val eq = pair.indexOf('=')
        if (eq <= 0) return null
        return pair.substring(0, eq).trim() to pair.substring(eq + 1).trim()
    }
}
