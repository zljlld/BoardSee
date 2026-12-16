package app.banjian.reader

import android.content.Intent
import android.webkit.*
import android.text.TextUtils
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.*
import org.json.JSONObject

// 只将正文的常用排版、图片、链接转换为阅读页，不加载原站界面或脚本。
private fun esc(s: String) = TextUtils.htmlEncode(s)
private val tags = setOf("p","div","br","h1","h2","h3","h4","h5","strong","b","i","em",
    "blockquote","pre","code","ul","ol","li","table","tr","th","td","hr","sub","sup","u","s")
private val element = Regex("""(?is)<(/?)([a-z][a-z0-9]*)\b([^>]*)>""")
private val attribute = Regex("""(?i)\b(src|href)\s*=\s*["']([^"']+)["']""")
private val markdown = Regex("""(!?)\[([^\]\n]*)\]\((https?://[^)\s]+|/[^)\s]+)\)""")

private fun pic(src:String): String {
    val url = imageUrl(src, 1080)
    return if(url.isBlank()) "" else """<img loading="lazy" src="${esc(url)}">"""
}
private fun anchor(href: String): String {
    val url = when {
        href.startsWith("//") -> "https:$href"
        href.startsWith("/") -> SITE+href
        else -> href
    }
    return if(url.startsWith("https://") || url.startsWith("http://")) "<a href=\"" + esc(url) + "\">" else "<a>"
}
private val plainBili=Regex("""(?i)https?://(?:(?:[a-z0-9-]+\.)*bilibili\.com|b23\.tv)/[a-z0-9_./?&=%+#~-]+""")
private val plainProject = Regex("""(?i)(?<![a-z0-9_.@=/?&:%-])https?://(?:www\.)?oshwhub\.com/[a-z0-9_.-]+/[a-z0-9_.-]+/?(?![a-z0-9_./-])""")
private fun linkText(html:String):String {
    // 只处理标签之间的裸链接，跳过作者已经写好的链接和代码块。
    val parts=Regex("""(?is)<a\b[^>]*>.*?</a>|<pre>.*?</pre>|<code>.*?</code>|<[^>]*>|[^<]+|<""")
    return parts.replace(html) { part ->
        if(part.value.startsWith("<")) return@replace part.value
        val linked = plainProject.replace(part.value) { match ->
            val url = match.value.trimEnd('.')
            if (articlePath(url) == null) match.value
            else anchor(url) + url + "</a>" + match.value.drop(url.length)
        }
        plainBili.replace(linked) {
            anchor(it.value.replace("&amp;","&"))+"在哔哩哔哩观看 ↗</a>"
        }
    }
}
private fun body(text: String, md: Boolean): String {
    val clean = element.replace(text) { t ->
        val name = t.groupValues[2].lowercase()
        val arg = attribute.find(t.groupValues[3])?.groupValues?.get(2).orEmpty().replace("&amp;","&")
        when (name) {
            "img" -> pic(arg)
            "iframe" -> biliUrl(arg)?.let { anchor(it.toString())+"在哔哩哔哩观看 ↗</a>" }.orEmpty()
            "a" -> if (t.groupValues[1]=="/") "</a>" else anchor(arg)
            in tags -> "<" + t.groupValues[1] + name + ">"
            else -> ""
        }
    }
    if (!md) return clean
    var code = false
    val bold = Regex("""\*\*(.+?)\*\*""")
    val title = Regex("""^#{1,6}\s+""")
    return clean.lineSequence().joinToString("\n") { raw ->
        val line = raw.trim()
        when {
            line.startsWith("~~~") || line.startsWith("\u0060\u0060\u0060") -> {
                code = !code
                if(code) "<pre>" else "</pre>"
            }
            code -> esc(raw)
            else -> {
                val formatted = markdown.replace(bold.replace(line,"<b>$1</b>")) { match ->
                    val url = match.groupValues[3]
                    if(match.groupValues[1]=="!") pic(url)
                    else anchor(url) + esc(match.groupValues[2]) + "</a>"
                }
                when {
                    line.isBlank() -> ""
                    title.containsMatchIn(line) -> "<h3>" + formatted.replaceFirst(title,"") + "</h3>"
                    line.startsWith("> ") -> "<blockquote>" + formatted.drop(2) + "</blockquote>"
                    line.startsWith("<") -> formatted
                    else -> "<p>$formatted</p>"
                }
            }
        }
    }
}

private fun document(p:Project,detail: JSONObject?):String {
    val license = detail?.str("license").orEmpty()
    val content = detail?.str("content").orEmpty().take(900000)
    val article = when {
        detail == null -> "<p>正文暂时加载失败，可复制项目链接后在浏览器查看。</p>"
        content.isBlank() -> "<p>更多工程资料请到原站查看。</p>"
        else -> linkText(body(content,detail.str("text_editor_type")=="markdown"))
    }
    // 正文一开始就有项目照片时，省去重复的封面。
    val startsWithImage = Regex("""^\s*(?:<(?:div|p|br)>\s*)*<img """).containsMatchIn(article)
    val thumb = if (startsWithImage) "" else imageUrl(p.thumb,1080)
    return """
    <!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=5">
    <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https://image.lceda.cn https://static.oshwhub.com https://image.oshwhub.com; style-src 'unsafe-inline'">
    <style>
    *{box-sizing:border-box}body{margin:0;font:16px/1.78 sans-serif;overflow-wrap:anywhere;color:#1b2826}
    main{padding:0 18px 40px;margin:auto;max-width:800px}h1{font-size:23px;margin:18px 0 9px;line-height:1.42}
    h2,h3{font-size:19px;line-height:1.55;margin:22px 0 10px}p{margin:10px 0}
    img{max-width:100%;height:auto;display:block;border-radius:8px;margin:10px auto}
    .cover{width:100%;max-width:800px;border-radius:0;margin:0 auto}
    .meta,footer{color:#687573;font-size:13px;margin:10px 0 16px}
    blockquote{margin:16px 0;padding:12px 14px;background:#eff7f4;border-radius:10px;color:#34564d;font-size:15px}
    a{color:#007e69}hr{border:0;border-top:1px solid #e6ebe9;margin:20px 0}
    pre,table{display:block;overflow:auto;background:#f5f7f6;padding:10px;border-radius:8px}
    td,th{border:1px solid #dae5e1;padding:4px}ul,ol{padding-left:23px}
    </style></head><body>
    ${if(thumb.isEmpty()) "" else "<img class=cover src=\"" + esc(thumb) + "\">"}
    <main><h1>${esc(p.title)}</h1>
    <div class=meta>${esc(p.date)}　${compact(p.views)} 浏览　${compact(p.likes)} 赞　${compact(p.comments)} 评论</div>
    ${if(p.intro.isNotBlank()) "<blockquote>" + esc(p.intro) + "</blockquote>" else ""}
    <hr>$article<hr>
    <footer>作者 · ${esc(p.author)}<br>来源 · 立创开源硬件平台<br>${esc(license)}</footer></main></body></html>
    """.trimIndent()
}

@Composable
internal fun Article(vm: Reader,screen: Screen.Post) {
    val p = screen.project
    val context = LocalContext.current
    var creator by remember { mutableStateOf(p.creator) }
    var comments by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var previews by remember { mutableStateOf(emptyList<Drawing>()) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val schScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val pcbScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val selected = screen.section
    LaunchedEffect(detail,retry) {
        val data = detail ?: return@LaunchedEffect
        failed = false
        try {
            previews = withContext(Dispatchers.Default) { drawings(data) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        if (previews.none { it.kind == screen.section }) screen.section = "正文"
        if (!failed) detail = null
    }
    var page by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(p.id) {
        val data = try { screen.detail.also { screen.detail = null } ?: result("$SITE/api/project/" + p.id) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        detail=data
        creator=creatorOf(data?.optJSONObject("owner")) ?: creator
        page = withContext(Dispatchers.Default) { document(p,data) }
    }
    Column(Modifier.fillMaxSize().background(White)) {
        Row(Modifier.fillMaxWidth().height(55.dp).padding(horizontal=5.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Tool(Icons.AutoMirrored.Rounded.ArrowBack,"返回",onClick=vm::back)
            Row(Modifier.weight(1f).fillMaxHeight().clickable {
                val author = creator
                if (author!=null) vm.viewAuthor(author)
                else android.widget.Toast.makeText(context,"作者信息暂不可用",android.widget.Toast.LENGTH_SHORT).show()
            },verticalAlignment=Alignment.CenterVertically) {
                Photo(p.avatar,p.author,Modifier.size(33.dp).clip(CircleShape),true)
                Text(p.author,Modifier.padding(horizontal=9.dp),fontWeight=FontWeight.Bold,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            creator?.let { FollowButton(vm,it) }
            Tool(Icons.Outlined.Share,"分享链接",size=22) {
                val share=Intent(Intent.ACTION_SEND).apply {
                    type="text/plain"
                    putExtra(Intent.EXTRA_TEXT,p.title+"\n"+p.link)
                }
                context.startActivity(Intent.createChooser(share,"分享项目"))
            }
        }
        if (previews.isNotEmpty()) DrawingTabs(previews,selected) { screen.section=it }
        if (failed) TextButton({ retry++ },Modifier.fillMaxWidth()) { Text("图纸加载失败，点此重试") }
        Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
            val html = page
            if(html==null) CircularProgressIndicator(Modifier.size(28.dp),strokeWidth=3.dp)
            else AndroidView(modifier=Modifier.fillMaxSize(),factory={ ctx ->
                WebView(ctx).apply {
                    settings.apply {
                        javaScriptEnabled=false
                        allowContentAccess=false
                        allowFileAccess=false
                        builtInZoomControls=true
                        displayZoomControls=false
                    }
                    webViewClient=object: WebViewClient() {
                        override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                            if (request.isForMainFrame && request.hasGesture()) {
                                val url = request.url.toString()
                                val path = articlePath(url)
                                if (path != null) vm.openPath(path) else openArticleUrl(ctx,url)
                            }
                            return true
                        }
                    }
                    loadDataWithBaseURL("https://reader.invalid/",html,"text/html","utf-8",null)
                }
            },onRelease={it.destroy()},update={ view ->
                view.visibility = if (selected == "正文") android.view.View.VISIBLE else android.view.View.INVISIBLE
            })
            if (selected != "正文" && previews.isNotEmpty()) key(selected) {
                DrawingList(previews.filter { it.kind == selected },if (selected == "PCB") pcbScroll else schScroll)
            }
        }
        HorizontalDivider(color=Line)
        Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            val marked = vm.saved.any { it.id==p.id }
            SaveButton(marked) { vm.bookmark(p) }
            Row(Modifier.height(46.dp).clickable { comments=true }.padding(horizontal=10.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Outlined.ChatBubbleOutline,null,Modifier.size(20.dp))
                Text("  评论 "+compact(p.comments),fontSize=14.sp)
            }
            Spacer(Modifier.weight(1f))
            Button({vm.copyProject(p)},contentPadding=PaddingValues(horizontal=16.dp)) {
                Text("复制项目链接",fontSize=14.sp)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Outlined.ContentCopy,null,Modifier.size(17.dp))
            }
        }
    }
    if(comments) Comments(p,creator?.id) { comments=false }
}
