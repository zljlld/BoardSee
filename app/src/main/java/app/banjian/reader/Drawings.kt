package app.banjian.reader

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject

internal data class Drawing(val kind: String, val title: String, val url: String)

private fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

private fun JSONObject.label() = str("display_title").ifBlank { str("title") }
    .ifBlank { str("display_name") }.ifBlank { str("name") }

// 使用原站已生成的预览，不对原图做封面缩放。
internal suspend fun drawings(detail: JSONObject): List<Drawing> {
    val images = mutableListOf<Drawing>()
    fun add(kind: String, item: JSONObject?, board: String = "") {
        if (item == null) return
        val raw = item.str("thumb").trim()
        val url = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://") -> "https://" + raw.drop(7)
            else -> raw
        }
        val uri = Uri.parse(url)
        if (uri.scheme != "https" || uri.userInfo != null ||
            uri.host !in setOf("image-pro.lceda.cn","image.lceda.cn","image.oshwhub.com","static.oshwhub.com")) return
        val title = listOf(board,item.label()).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        images += Drawing(kind,title.ifBlank { kind },url)
    }
    fun schematic(group: JSONObject?, board: String) {
        group?.optJSONArray("documents").objects().forEach { add("原理图",it,board) }
    }
    if (detail.str("origin") == "pro") {
        val data = result("$SITE/api/project/" + detail.getString("uuid") + "/proImages")
        for (board in data.optJSONArray("boards").objects()) {
            schematic(board.optJSONObject("schematic"),board.label())
            add("PCB",board.optJSONObject("pcb_info"),board.label())
        }
        data.optJSONArray("out_schematics").objects().forEach { schematic(it,it.label()) }
        data.optJSONArray("out_pcbs").objects().forEach { add("PCB",it) }
        data.optJSONArray("panels").objects().forEach { add("PCB",it,"拼板") }
    }
    for (doc in detail.optJSONArray("version_documents").objects()) {
        when (doc.optInt("docType")) {
            1,8 -> add("原理图",doc)
            3 -> add("PCB",doc)
        }
    }
    return images.distinctBy { it.kind to it.url }
}

@Composable
internal fun DrawingTabs(items: List<Drawing>, selected: String, select: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(White)) {
        for (title in listOf("正文","原理图","PCB")) {
            val count = items.count { it.kind == title }
            if (count == 0 && title != "正文") continue
            val active = title == selected
            Box(Modifier.weight(1f).height(46.dp).selectable(active) { select(title) },
                contentAlignment=Alignment.Center) {
                Text(if (count == 0) title else "$title  $count",fontSize=15.sp,
                    color=if (active) Green else Muted,fontWeight=if (active) FontWeight.Bold else FontWeight.Normal)
                if (active) Box(Modifier.align(Alignment.BottomCenter).size(30.dp,3.dp)
                    .background(Green,RoundedCornerShape(3.dp)))
            }
        }
    }
    HorizontalDivider(color=Line)
}

@Composable
private fun DrawingImage(item: Drawing, content: @Composable (Bitmap) -> Unit) {
    var attempt by remember(item) { mutableIntStateOf(0) }
    var failed by remember(item,attempt) { mutableStateOf(false) }
    var bitmap by remember(item,attempt) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item,attempt) {
        bitmap = photo(item.url)
        failed = bitmap == null
    }
    val loaded = bitmap
    when {
        loaded != null -> content(loaded)
        failed -> Button({ attempt++ }) { Text("图片加载失败，重试") }
        else -> CircularProgressIndicator(Modifier.size(26.dp),color=Green,strokeWidth=2.dp)
    }
}

@Composable
internal fun DrawingList(items: List<Drawing>, state: LazyListState) {
    var current by remember { mutableIntStateOf(-1) }
    LazyColumn(Modifier.fillMaxSize().background(Mist),state=state,contentPadding=PaddingValues(12.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        itemsIndexed(items,key={ _,item -> item.url }) { index,item ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(White)) {
                Row(Modifier.fillMaxWidth().padding(14.dp,12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(item.title,Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.SemiBold,
                        maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text("  ${index+1} / ${items.size}",color=Muted,fontSize=13.sp)
                }
                Box(Modifier.fillMaxWidth().aspectRatio(1.4f).clickable(onClickLabel="放大查看") { current=index },
                    contentAlignment=Alignment.Center) {
                    DrawingImage(item) { Image(it.asImageBitmap(),item.title,Modifier.fillMaxSize()) }
                }
                TextButton({current=index},Modifier.align(Alignment.CenterHorizontally)) {
                    Icon(Icons.Outlined.Fullscreen,null,Modifier.size(21.dp))
                    Text(" 放大查看")
                }
            }
        }
    }
    if (current in items.indices) DrawingViewer(items,current,{current=it},{current=-1})
}

@Composable
private fun DrawingViewer(items: List<Drawing>, index: Int, change: (Int)->Unit, close: ()->Unit) {
    val item = items[index]
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                Tool(Icons.Outlined.Close,"关闭大图",White,onClick=close)
                Text(item.title,Modifier.weight(1f).padding(horizontal=8.dp),color=White,
                    maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=15.sp)
            }
            key(item.url) {
                var scale by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                var size by remember { mutableStateOf(IntSize.Zero) }
                var fitted by remember { mutableStateOf(Size.Zero) }
                fun zoom(factor: Float, pan: Offset, center: Offset) {
                    val next = (scale*factor).coerceIn(1f,10f)
                    val focus = center - Offset(size.width/2f,size.height/2f)
                    val moved = (offset-focus)*(next/scale)+focus+pan
                    val dx = ((fitted.width*next-size.width)/2).coerceAtLeast(0f)
                    val dy = ((fitted.height*next-size.height)/2).coerceAtLeast(0f)
                    offset = Offset(moved.x.coerceIn(-dx,dx),moved.y.coerceIn(-dy,dy))
                    scale = next
                }
                Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { size=it }
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap={ zoom(if(scale>1f) 1f/scale else 3f,Offset.Zero,it) }) }
                    .pointerInput(Unit) { detectTransformGestures { center,pan,factor,_ -> zoom(factor,pan,center) } },
                    contentAlignment=Alignment.Center) {
                    DrawingImage(item) {
                        val fit = minOf(size.width.toFloat()/it.width,size.height.toFloat()/it.height)
                        SideEffect { fitted = Size(it.width*fit,it.height*fit) }
                        Image(it.asImageBitmap(),item.title,Modifier.fillMaxSize().graphicsLayer {
                            scaleX=scale; scaleY=scale
                            translationX=offset.x; translationY=offset.y
                        }.background(White))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(8.dp),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                val colors = ButtonDefaults.textButtonColors(contentColor=White,disabledContentColor=White.copy(alpha=.32f))
                TextButton({change(index-1)},enabled=index>0,colors=colors) { Text("上一张") }
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("${index+1} / ${items.size}",color=White,fontSize=14.sp)
                    Text("双击或双指缩放",color=White.copy(alpha=.75f),fontSize=12.sp)
                }
                TextButton({change(index+1)},enabled=index<items.lastIndex,colors=colors) { Text("下一张") }
            }
        }
    }
}
