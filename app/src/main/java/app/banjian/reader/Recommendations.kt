package app.banjian.reader

import android.content.SharedPreferences
import kotlinx.coroutines.*
import java.io.IOException
import kotlin.math.ln
import kotlin.random.Random

// 每个来源单独翻页，任何一个来源暂时不可用时仍可从其余来源取作品。
internal class Recommendations(private val prefs: SharedPreferences) {
    private val sources = listOf("推荐", "最新", "高赞")
    private val next = sources.associateWith { prefs.getInt("next_$it",1) }.toMutableMap()
    private val sent = prefs.getString("sent","").orEmpty().split(',').filter { it.isNotBlank() }.toMutableSet()
    private var generation = 0
    private var secondary = prefs.getInt("secondary",1)
    private var spare = emptyList<Project>()

    fun reset() {
        generation++
        sent.clear()
        spare = emptyList()
        prefs.edit().remove("sent").apply()
    }

    // 仅从 1.3 迁移一次首页缓存，避免每次启动都把旧缓存标记成刚推荐过。
    fun migrate(cache: List<Project>) {
        if (!prefs.contains("sent") && cache.isNotEmpty()) record(cache,true)
    }

    private fun record(items: List<Project>, persist: Boolean) {
        for (p in items) {
            sent.remove(p.id)
            sent.add(p.id)
        }
        while (sent.size > 1200) sent.remove(sent.first())
        if (persist) prefs.edit().putString("sent",sent.joinToString(",")).apply()
    }

    private data class Page(val sort: String, val items: List<Project>, val next: Int)

    private suspend fun load(sort: String, index: Int): Page? = try {
        val data = result(Query(sort).url(index))
        val items = decodeProjects(data.getJSONArray("lists"))
        Page(sort,items,if (items.isEmpty() || index >= data.optInt("totalPage",Int.MAX_VALUE)) 1 else index+1)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) { null }

    suspend fun batch(current: List<Project>, saved: List<Project>, recent: List<Project>,
                      following: List<Creator>, persist: Boolean): List<Project> {
        val start = generation
        val blocked = sent.toMutableSet()
        for (list in listOf(current,saved,recent)) list.mapTo(blocked) { it.id }
        val candidates = linkedMapOf<String,Project>()
        fun add(items: List<Project>) {
            for (p in items) if (p.id !in blocked) candidates[p.id] = p
        }
        add(spare)
        val cursor = next.toMutableMap()
        var alternate = secondary
        // 有足够的候选时直接复用，避免为每次滚动都额外请求多页。
        for (round in 0..2) {
            if (candidates.size >= if (round == 0) 30 else 20) break
            val pages = coroutineScope {
                listOf(sources.first(),sources[alternate]).map { sort ->
                    async(Dispatchers.Default) { load(sort,cursor.getValue(sort)) }
                }.awaitAll().filterNotNull()
            }
            if (pages.isEmpty()) {
                if (candidates.isEmpty()) throw IOException("推荐暂不可用")
                break
            }
            for (page in pages) {
                cursor[page.sort] = page.next
                add(page.items)
            }
            alternate = 3 - alternate
        }
        val ranked = withContext(Dispatchers.Default) {
            rank(candidates.values, saved, recent, following)
        }
        // 网络失败或筛选被取消时不推进位置。页码与推荐记录分开保存。
        secondary = alternate
        next.putAll(cursor)
        prefs.edit().apply {
            for ((sort,index) in next) putInt("next_$sort",index)
            putInt("secondary",secondary)
        }.apply()
        val picked = ranked.mapTo(hashSetOf()) { it.id }
        if (start == generation) {
            spare = candidates.values.filterNot { it.id in picked }.takeLast(40)
            if (ranked.isNotEmpty()) record(ranked,persist)
        }
        return ranked
    }
}

private val interests = listOf("STM32","ESP32","ESP8266","Arduino","FPGA","树莓派","机器人","智能车",
    "电源","电机","音频","示波器","仪表","键盘","显示","墨水屏","时钟","蓝牙","无线","传感器",
    "充电","打印","开关","RISC-V","单片机","桌面","手表","物联网","智能家居","LoRa","CH32","RP2040")

private fun Project.subjects(): List<String> {
    val text = title + " " + intro.take(160)
    return interests.filter { text.contains(it,ignoreCase=true) }
}

private fun rank(pool: Collection<Project>, saved: List<Project>, recent: List<Project>,
                 following: List<Creator>): List<Project> {
    val weights = mutableMapOf<String,Double>()
    fun learn(items: List<Project>, weight: Double) {
        items.take(40).forEachIndexed { index,p ->
            for (tag in p.subjects()) weights[tag] = (weights[tag] ?: 0.0) + weight / (1 + index / 10.0)
        }
    }
    learn(saved,2.0)
    learn(recent,1.0)
    val followed = following.mapTo(hashSetOf()) { it.id }
    // 限制热门作品的优势，给新作和陌生主题留出位置。
    val scores = pool.associateWith { p ->
        val affinity = p.subjects().maxOfOrNull { weights[it] ?: 0.0 } ?: 0.0
        val popularity = ln(1.0 + p.likes + p.stars + p.comments).coerceAtMost(7.0)
        affinity.coerceAtMost(4.0) + (if (p.creator?.id in followed) 3.0 else 0.0) +
            popularity * 0.22 + Random.nextDouble(1.6)
    }.toMutableMap()
    val authors = mutableMapOf<String,Int>()
    val authorKeys = pool.associateWith { it.creator?.id ?: it.link.substringBeforeLast('/') }
    val result = mutableListOf<Project>()
    while (scores.isNotEmpty() && result.size < 20) {
        val explore = result.size % 4 == 3
        val choice = scores.keys.maxBy { p ->
            val author = authorKeys.getValue(p)
            val penalty = (authors[author] ?: 0) * 3.0 +
                (if (result.lastOrNull()?.let { authorKeys[it] } == author) 6.0 else 0.0)
            (if (explore) Random.nextDouble() else scores.getValue(p)) - penalty
        }
        scores.remove(choice)
        val author = authorKeys.getValue(choice)
        authors[author] = (authors[author] ?: 0) + 1
        result.add(choice)
    }
    return result
}
