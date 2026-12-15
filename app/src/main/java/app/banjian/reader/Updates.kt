package app.banjian.reader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId

internal const val REPOSITORY = "https://github.com/zljlld/BoardSee"
private const val LATEST = "https://api.github.com/repos/zljlld/BoardSee/releases/latest"

internal sealed interface UpdateState {
    object Idle : UpdateState
    object Checking : UpdateState
    data class Failure(val message: String) : UpdateState
    data class Release(
        val version: String, val comparison: Int, val date: String, val notes: String,
        val page: String, val apk: String?
    ) : UpdateState
}

// 按主、次、修订版本逐段比较，避免把 1.10.0 当成比 1.9.0 更旧。
private val versionPattern = Regex("""[vV]?(\d{1,9})\.(\d{1,9})(?:\.(\d{1,9}))?""")
private fun versionNumbers(value: String): List<Int> {
    val parts = requireNotNull(versionPattern.matchEntire(value)).groupValues
    return parts.drop(1).map { it.toIntOrNull() ?: 0 }
}

internal fun parseRelease(data: JSONObject, installed: String): UpdateState.Release {
    require(!data.getBoolean("draft") && !data.getBoolean("prerelease"))
    val tag = data.getString("tag_name").trim()
    val remote = versionNumbers(tag)
    val local = versionNumbers(installed)
    val comparison = remote.indices.firstOrNull { remote[it] != local[it] }
        ?.let { remote[it].compareTo(local[it]) } ?: 0
    val assets = data.optJSONArray("assets")
    val prefix = "$REPOSITORY/releases/download/$tag/"
    // 只提供当前仓库、当前标签下的正式 APK，不从说明文字中提取下载地址。
    val apk = (0 until (assets?.length() ?: 0)).firstNotNullOfOrNull { i ->
        val asset = assets?.optJSONObject(i) ?: return@firstNotNullOfOrNull null
        val name = asset.str("name")
        val url = asset.str("browser_download_url")
        url.takeIf {
            asset.str("state") == "uploaded" && asset.optLong("size") > 0 &&
                name.matches(Regex("""BoardSee-[0-9.]+\.apk""")) && it == prefix + name
        }
    }
    val notes = data.str("body").replace("\r","")
        .substringBefore("\nSHA-256").trim()
        .replace(Regex("""(?m)^#{1,6}\s+"""),"")
        .replace(Regex("""(?m)^[-*] +"""),"•  ")
        .replace("**","").replace("\u0060","")
        .take(6000).ifBlank { "本次发布没有附带更新说明。" }
    val date = runCatching {
        Instant.parse(data.str("published_at")).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    }.getOrDefault("")
    return UpdateState.Release(remote.joinToString("."),comparison,date,notes,
        "$REPOSITORY/releases/tag/$tag",apk)
}

// 唯一调用点是设置页的检查按钮，无定时任务、启动检查、后台下载或自动安装。
internal suspend fun checkForUpdate(): UpdateState = withContext(Dispatchers.IO) {
    val connection = URL(LATEST).openConnection() as HttpURLConnection
    try {
        connection.useCaches = false
        connection.connectTimeout = 10000
        connection.readTimeout = 15000
        connection.setRequestProperty("Accept","application/vnd.github+json")
        connection.setRequestProperty("User-Agent","BoardSee-Android")
        connection.setRequestProperty("X-GitHub-Api-Version","2022-11-28")
        when (connection.responseCode) {
            200 -> connection.inputStream.bufferedReader().use {
                parseRelease(JSONObject(it.readText()), BuildConfig.VERSION_NAME)
            }
            403,429 -> UpdateState.Failure("GitHub 暂时限制了访问，请稍后重试。")
            404 -> UpdateState.Failure("没有找到公开的正式版本，请查看发布记录。")
            else -> UpdateState.Failure("GitHub 暂时不可用，请稍后重试。")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        UpdateState.Failure("连接 GitHub 失败，请检查网络后重试。")
    } catch (_: Exception) {
        UpdateState.Failure("无法识别版本信息，请查看 GitHub 发布记录。")
    } finally {
        connection.disconnect()
    }
}
