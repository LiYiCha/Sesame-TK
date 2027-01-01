package fansirsqi.xposed.sesame.task.otherTask2.eleme

import java.net.URLDecoder

/**
 * 饿了么扭蛋任务 URL 与 Hash 片段查询参数解析工具。
 */
internal object ElemeGashaponUrlHelper {

    fun parseUrlAndFragmentParams(fullUrl: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun collectQuery(query: String?) {
            if (query.isNullOrBlank()) return
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val k = pair.substring(0, eq)
                val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }
                    .getOrDefault(pair.substring(eq + 1))
                if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
            }
        }
        val hashIdx = fullUrl.indexOf('#')
        val mainPart = if (hashIdx >= 0) fullUrl.substring(0, hashIdx) else fullUrl
        val qIdx = mainPart.indexOf('?')
        if (qIdx >= 0) collectQuery(mainPart.substring(qIdx + 1))
        if (hashIdx >= 0) {
            val frag = fullUrl.substring(hashIdx + 1)
            val fQIdx = frag.indexOf('?')
            collectQuery(if (fQIdx >= 0) frag.substring(fQIdx + 1) else frag.trimStart('/'))
        }
        return out
    }
}
