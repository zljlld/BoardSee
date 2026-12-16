package app.banjian.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.FileNotFoundException

// 分享文案可以包含标题和标点，但只提取站内的「作者/项目」两段路径。
private val linkPattern = Regex(
    """(?i)(?<![a-z0-9_.@=/?&:%-])https?://(?:www\.)?oshwhub\.com/([a-z0-9_-][a-z0-9_.-]{0,99})/([a-z0-9_-](?:[a-z0-9_.-]{0,198}[a-z0-9_-])?)/?(?=[?#\s，。！？、；：）】》…“”"'<>),!;\]]|[.](?:\s|$)|$)"""
)
private val otherPages = setOf("api","explore","search","article","articles","activities","user",
    "login","register","settings","account","project_tags","collections","static","_next","help","forum")

internal fun projectPath(text: CharSequence): String? {
    if (text.length !in 20..8192) return null
    for (match in linkPattern.findAll(text)) {
        val (_, owner, slug) = match.groupValues
        if (owner.lowercase() !in otherPages) return "$owner/$slug"
    }
    return null
}

internal fun articlePath(url: String): String? {
    val base = url.substringBefore('?').substringBefore('#')
    if (!linkPattern.matches(base)) return null
    return projectPath(base)
}

private val pageId = Regex("""&quot;projectid&quot;:&quot;([a-fA-F0-9]{32})&quot;""")
private val dataId = Regex(""""data":\{"uuid":"([a-fA-F0-9]{32})"""")

// 分享链接不包含 UUID。先从公开页面读取项目编号，再核对详情中的路径和发布状态。
internal suspend fun lookupProject(path: String): JSONObject? {
    val id = withContext(Dispatchers.IO) {
        try {
            request("$SITE/$path") { connection ->
                val html = connection.inputStream.bufferedReader().use { it.readText() }
                (pageId.find(html) ?: dataId.find(html.replace("\\\"", "\"")))?.groupValues?.get(1)
            }
        } catch (_: FileNotFoundException) { null }
    } ?: return null
    return result("$SITE/api/project/$id").takeIf {
        it.str("uuid") == id && it.str("path").trimStart('/').equals(path,ignoreCase=true)
            && it.optBoolean("public") && it.optBoolean("publish") && !it.optBoolean("is_hide")
    }
}
