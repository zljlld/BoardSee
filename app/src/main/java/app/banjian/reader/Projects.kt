package app.banjian.reader

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.*
import java.net.URL
import java.net.HttpURLConnection
import java.io.IOException
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

const val SITE = "https://oshwhub.com"
val sorts = linkedMapOf("推荐" to "default", "最新" to "new", "高赞" to "like")
// 空值的专题使用站内关键词；其余使用开源广场的分类。
val topics = linkedMapOf(
    "全部" to "", "STM32" to "", "ESP32" to "", "机器人" to "",
    "智能车" to "",
    "电赛" to "ba5ad53831384c3eb18e0e7189c426de",
    "电源" to "", "测量仪表" to "3c31dae7077a4424b395e8ffe4399b18",
    "FPGA" to "b9dc4e4d3185457fb0b036697c60c304",
    "Arduino" to "656035358f114d88a6d7ae9f2f008004",
    "3D 打印" to "b1c9d5d5c0854e26b7bfdde36bfe685f",
    "树莓派" to "68fb2b4eacf244b6b99e208bd0c0453c",
    "智能硬件" to "efa056f8f1904cc3a0c5095aff7b1ecc",
    "电路模块" to "c2e7a00699a2440ca5880a96466ee387"
)

fun JSONObject.str(key: String) = optString(key).takeUnless { it == "null" }.orEmpty()
fun imageUrl(raw: String, width: Int): String {
    val url = when {
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("http://") -> "https://" + raw.drop(7)
        else -> raw
    }
    val uri = Uri.parse(url)
    if (uri.scheme != "https" || uri.host !in setOf("image.lceda.cn", "static.oshwhub.com", "image.oshwhub.com")) return ""
    if (uri.host != "image.lceda.cn" || uri.query != null) return url
    return url + "?x-oss-process=image/resize,w_" + width + ",m_lfit/format,webp"
}

class Project(json: JSONObject) {
    val id = json.getString("uuid")
    val title = json.str("name").trim()
    val link = "$SITE/" + json.str("path").trimStart('/')
    val thumb = json.str("thumb")
    private val owner = json.optJSONObject("owner") ?: JSONObject()
    val author = owner.str("nickname").ifBlank { owner.str("username").ifBlank { "开源作者" } }
    val avatar = imageUrl(owner.str("avatar"), 96)
    val intro = json.str("introduction").trim()
    val published = json.str("oshwhub_publish_at")
    val date = published.take(10)
    val creator = creatorOf(owner)
    private val counts = json.optJSONObject("count") ?: JSONObject()
    val views = counts.optInt("views")
    val likes = counts.optInt("like")
    val stars = counts.optInt("star")
    val comments = json.optInt("comments_count")
    // 仅在本地保存列表展示所需的字段
    val record = JSONObject().apply {
        for (key in listOf("uuid","path","thumb","name","introduction","oshwhub_publish_at","comments_count"))
            put(key, json.opt(key))
        put("owner", creator?.record() ?: JSONObject().put("nickname", author).put("avatar", avatar))
        put("count", counts)
    }
}

fun decodeProjects(data: JSONArray) = (0 until data.length()).mapNotNull {
    runCatching { Project(data.getJSONObject(it)) }.getOrNull()
}.distinctBy { it.id }

data class Query(val sort: String = "推荐", val topic: String = "全部", val search: String = "") {
    fun url(page: Int): String {
        val tag = topics[topic].orEmpty()
        val key = search.ifEmpty { if (tag.isEmpty() && topic != "全部") topic else "" }
        return "$SITE/api/project?page=$page&pageSize=20&type=" + sorts[sort] +
            "&origin=all&projectTag=$tag&keywords=" + Uri.encode(key) + "&public=true"
    }
}

internal fun <T> request(url: String, read: (HttpURLConnection) -> T): T {
    val connection = URL(url).openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = 9000
        connection.readTimeout = 15000
        connection.useCaches = !url.startsWith(SITE)
        connection.setRequestProperty("User-Agent", "BoardSee/" + BuildConfig.VERSION_NAME + " (Android; public project reader)")
        connection.setRequestProperty("Referer", "$SITE/explore")
        if (connection.responseCode == 404) throw java.io.FileNotFoundException()
        if (connection.responseCode != 200) throw IOException("HTTP " + connection.responseCode)
        read(connection)
    } finally { connection.disconnect() }
}

suspend fun result(url: String) = withContext(Dispatchers.IO) {
    request(url) { c ->
        val data = c.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        if (!data.optBoolean("success")) throw IOException("数据暂不可用")
        data.getJSONObject("result")
    }
}

private val photos = object : LruCache<String, Bitmap>(32*1024*1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}
@OptIn(ExperimentalCoroutinesApi::class)
private val photoIO = Dispatchers.IO.limitedParallelism(5)
suspend fun photo(url: String): Bitmap? {
    if (url.isBlank()) return null
    return photos.get(url) ?: withContext(photoIO) {
        try {
            photos.get(url) ?: request(url) { c ->
                c.inputStream.use { BitmapFactory.decodeStream(it) }?.also { photos.put(url, it) }
            }
        } catch (_: IOException) { null }
    }
}

internal sealed interface Screen {
    class Post(val project: Project, var detail: JSONObject? = null): Screen {
        var section by mutableStateOf("正文")
    }
    class Profile(val creator: Creator): Screen
}

class Reader(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("reader", 0)
    private fun read(key: String) = runCatching {
        decodeProjects(JSONArray(prefs.getString(key,"[]")))
    }.getOrDefault(emptyList())
    private fun save(key: String, items: List<Project>) {
        prefs.edit().putString(key, JSONArray().apply { items.forEach { put(it.record) } }.toString()).apply()
    }
    private val recommendations = Recommendations(prefs)
    var single by mutableStateOf(prefs.getBoolean("single", false))
    var saved by mutableStateOf(read("saved"))
    var recent by mutableStateOf(read("recent"))
    var keepHistory by mutableStateOf(prefs.getBoolean("keepHistory",true))
        private set

    fun changeHistory(enabled: Boolean) {
        if (!enabled) {
            recommendations.reset()
            prefs.edit().remove("home").apply()
        }
        keepHistory = enabled
        prefs.edit().putBoolean("keepHistory",enabled).apply()
    }
    var page by mutableIntStateOf(0)
    var tab by mutableIntStateOf(0)
    internal val screens = mutableStateListOf<Screen>()
    private val currentPost get() = (screens.lastOrNull() as? Screen.Post)?.project

    fun back() {
        cancelLink()
        val post = screens.lastOrNull() as? Screen.Post
        if (post != null && post.section != "正文") post.section = "正文"
        else if (screens.isNotEmpty()) screens.removeAt(screens.lastIndex)
    }

    private fun push(screen: Screen) {
        // 保留前几页的 WebView 和阅读位置，限制连续跳转时的内存占用。
        if (screens.size >= 6) screens.removeAt(0)
        screens.add(screen)
    }

    var following by mutableStateOf(runCatching {
        val stored = JSONArray(prefs.getString("following","[]"))
        (0 until stored.length()).mapNotNull { creatorOf(stored.optJSONObject(it)) }
    }.getOrDefault(emptyList()))
        private set

    fun follow(author: Creator) {
        following = if (following.any { it.id == author.id }) following.filterNot { it.id == author.id }
                    else listOf(author) + following
        val records = JSONArray()
        following.forEach { records.put(it.record()) }
        prefs.edit().putString("following",records.toString()).apply()
    }

    fun viewAuthor(author: Creator) {
        cancelLink()
        push(Screen.Profile(author))
    }
    var autoOpen by mutableStateOf(prefs.getBoolean("autoOpen", true))
        private set
    var resolving by mutableStateOf(false)
        private set
    private var linkJob: Job? = null
    private var lastStamp = prefs.getLong("openedClipAt",0)
    private var pendingStamp = 0L
    private var lastPath: String? = null
    var query by mutableStateOf(Query())
    var feed by mutableStateOf(emptyList<Project>())
    var loading by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
    var error by mutableStateOf(false)
    var end by mutableStateOf(false)
    private var pending: Job? = null
    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                android.net.http.HttpResponseCache.install(app.cacheDir.resolve("images"),64L*1024*1024)
            }
        }
        if (keepHistory) recommendations.migrate(read("home"))
        else prefs.edit().remove("home").apply()
        fetch(first = true)
    }

    fun toggleView() {
        single = !single
        prefs.edit().putBoolean("single",single).apply()
    }
    fun bookmark(p: Project) {
        saved = if (saved.any { it.id == p.id }) saved.filterNot { it.id == p.id } else listOf(p) + saved
        save("saved", saved)
    }
    fun setClipboardEnabled(enabled: Boolean) {
        autoOpen = enabled
        prefs.edit().putBoolean("autoOpen",enabled).apply()
        if (!enabled) cancelLink()
    }

    fun alreadyHandled(stamp: Long) = stamp > 0 && (stamp == lastStamp || stamp == pendingStamp)

    fun cancelLink() {
        linkJob?.cancel()
        pendingStamp = 0L
        resolving = false
    }

    private fun handled(path: String, stamp: Long) {
        lastPath = path
        lastStamp = stamp
        if (stamp > 0) prefs.edit().putLong("openedClipAt",stamp).apply()
    }

    fun copyProject(p: Project) {
        val app = getApplication<Application>()
        try {
            val clipboard = app.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("项目链接",p.link))
            handled(p.link.removePrefix("$SITE/"),clipboard.primaryClipDescription?.timestamp ?: 0L)
            if (android.os.Build.VERSION.SDK_INT < 33)
                Toast.makeText(app,"已复制项目链接",Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(app,"系统未允许复制链接",Toast.LENGTH_SHORT).show()
        }
    }

    fun handleLink(path: String?, stamp: Long) {
        if (!autoOpen || alreadyHandled(stamp) || (stamp == 0L && path == lastPath)) return
        if (path == null) {
            lastStamp = stamp
            lastPath = null
            return
        }
        openPath(path,stamp)
    }

    // 文章点击没有剪贴板时间戳，始终可用，也不改变剪贴板处理状态。
    fun openPath(path: String, stamp: Long? = null) {
        cancelLink()
        fun accept() {
            if (stamp != null) handled(path,stamp)
        }
        val url = "$SITE/$path"
        if (currentPost?.link.equals(url,true)) {
            accept()
            return
        }
        val cached = sequenceOf(feed,saved,recent).flatten().firstOrNull { it.link.equals(url,true) }
        if (cached != null) {
            accept()
            open(cached)
            return
        }
        resolving = true
        pendingStamp = stamp ?: 0L
        linkJob = viewModelScope.launch {
            try {
                val data = lookupProject(path)
                accept()
                if (data != null) {
                    val project = Project(data)
                    if (currentPost?.id != project.id) show(project,data)
                } else if (stamp == null) {
                    Toast.makeText(getApplication(),"项目不存在或暂未公开", Toast.LENGTH_SHORT).show()
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                Toast.makeText(getApplication(),"暂时无法打开项目，请稍后重试", Toast.LENGTH_SHORT).show()
            } finally {
                if (isActive) {
                    pendingStamp = 0L
                    resolving = false
                }
            }
        }
    }

    fun open(p: Project) {
        cancelLink()
        show(p,null)
    }

    private fun show(p: Project, detail: JSONObject?) {
        rememberPost(p)
        push(Screen.Post(p,detail))
    }
    private fun rememberPost(p: Project) {
        if (!keepHistory) return
        recent = (listOf(p) + recent.filterNot { it.id == p.id }).take(120)
        save("recent", recent)
    }
    fun clearHistory() {
        recommendations.reset()
        prefs.edit().remove("home").apply()
        recent = emptyList()
        save("recent", recent)
    }

    fun filter(q: Query) {
        if (q == query) return
        pending?.cancel()
        query = q
        page = 0
        lastPage = Int.MAX_VALUE
        feed = emptyList()
        fetch(first = true)
    }
    private var lastPage = Int.MAX_VALUE
    private var previousBatch = emptySet<String>()

    fun fetch(first: Boolean = false, rotate: Boolean = false) {
        if (!first && (loading || end && !error)) return
        pending?.cancel()
        val batch = rotate && page > 0
        val next = if (batch && page < lastPage) page + 1 else if (first) 1 else page + 1
        loading = true
        refreshing = first
        error = false
        pending = viewModelScope.launch {
            try {
                if (query == Query()) {
                    val items = recommendations.batch(feed, saved, if (keepHistory) recent else emptyList(),
                        following, keepHistory)
                    if (items.isEmpty()) {
                        end = true
                        if (feed.isNotEmpty()) Toast.makeText(getApplication(),"暂时没有新推荐，请稍后再试",Toast.LENGTH_SHORT).show()
                    } else {
                        page = if (first) 1 else page+1
                        end = false
                        feed = if (first) items else feed + items
                        if (first && keepHistory) save("home",items)
                    }
                    return@launch
                }
                var index = next
                var response = result(query.url(index))
                if (batch && index > 1 && response.getJSONArray("lists").length()==0) {
                    index = 1
                    response = result(query.url(index))
                }
                val items = decodeProjects(response.getJSONArray("lists"))
                lastPage = response.optInt("totalPage",Int.MAX_VALUE).coerceAtLeast(1)
                if (first) {
                    previousBatch = if (batch) feed.takeLast(100).map { it.id }.toSet() else emptySet()
                    val fresh = items.filterNot { it.id in previousBatch }
                    feed = when {
                        !batch -> items
                        fresh.isNotEmpty() -> fresh
                        items.size > 1 -> items.drop(1) + items.first()
                        else -> items
                    }
                } else {
                    feed = (feed + items.filterNot { it.id in previousBatch }).distinctBy { it.id }
                }
                end = index >= lastPage || items.isEmpty()
                page = index
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                if (query == Query() && feed.isEmpty() && keepHistory) feed = read("home")
                error = true
                if (rotate) Toast.makeText(getApplication(),"刷新失败，已保留当前内容",Toast.LENGTH_SHORT).show()
            } finally {
                if (isActive) { loading = false; refreshing = false }
            }
        }
    }
}
