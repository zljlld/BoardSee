package app.banjian.reader

import android.text.Html
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

private val commentImage=Regex("""(?i)<img\b[^>]*?\bsrc=["']([^"']+)["']""")
private class Comment(json:JSONObject) {
    val id=json.getString("uuid")
    private val user=json.optJSONObject("creator")
    val name=user?.str("nickname").orEmpty().ifBlank { user?.str("username").orEmpty().ifBlank { "用户" } }
    val avatar=imageUrl(user?.str("avatar").orEmpty(),96)
    val userId=user?.str("uuid")
    val to=json.optJSONObject("to_user")?.str("nickname").orEmpty()
    val date=json.str("created_at").take(10)
    val likes=json.optInt("like")
    val pinned=json.optBoolean("is_top")
    private val raw=json.str("content")
    val text=Html.fromHtml(raw.replace("\n","<br>"),Html.FROM_HTML_MODE_COMPACT).toString()
        .replace("\uFFFC","").replace("[emojis:","[").trim()
    val images=commentImage.findAll(raw).map { imageUrl(it.groupValues[1],800) }.filter { it.isNotEmpty() }.toList()
    val replies:List<Comment> = parseComments(json.optJSONArray("replies"))
}

private fun parseComments(list:JSONArray?):List<Comment> =
    if(list==null) emptyList() else (0 until list.length()).map { Comment(list.getJSONObject(it)) }

@Composable
private fun CommentRow(c:Comment,authorId:String?,reply:Boolean=false) {
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp)) {
        Photo(c.avatar,c.name,Modifier.size(if(reply) 25.dp else 34.dp).clip(CircleShape),true)
        Column(Modifier.weight(1f).padding(start=9.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(c.name,Modifier.weight(1f,false),fontWeight=FontWeight.Bold,color=Ink,
                    fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(c.pinned) Text("  置顶",fontSize=12.sp,color=Green)
                if(authorId!=null && authorId==c.userId) Text("  作者",fontSize=12.sp,color=Green)
            }
            if(reply && c.to.isNotBlank()) Text("回复 @"+c.to,fontSize=12.sp,color=Green)
            if(c.text.isNotBlank()) Text(c.text,Modifier.padding(top=4.dp),fontSize=15.sp,lineHeight=22.sp)
            c.images.forEach { url ->
                val bitmap by produceState<android.graphics.Bitmap?>(null,url) { value=photo(url) }
                bitmap?.let {
                    Image(it.asImageBitmap(),"评论图片",Modifier.padding(top=6.dp).fillMaxWidth()
                        .heightIn(max=300.dp).clip(RoundedCornerShape(10.dp)),contentScale=ContentScale.Fit)
                } ?: Text("图片",fontSize=12.sp,color=Muted)
            }
            Text(c.date + if(c.likes>0) "    "+c.likes+" 赞" else "",Modifier.padding(top=5.dp),color=Muted,fontSize=12.sp)
            if(c.replies.isNotEmpty()) {
                var expand by rememberSaveable(c.id) { mutableStateOf(false) }
                Text(if(expand) "收起回复" else "展开 "+c.replies.size+" 条回复",
                    Modifier.clickable { expand=!expand }.padding(vertical=9.dp),color=Green,fontWeight=FontWeight.Medium,fontSize=14.sp)
                if(expand) Column(Modifier.fillMaxWidth().background(Mist,RoundedCornerShape(10.dp)).padding(horizontal=9.dp)) {
                    c.replies.forEach { CommentRow(it,authorId,true) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Comments(p:Project,authorId:String?,dismiss:()->Unit) {
    var list by remember { mutableStateOf(emptyList<Comment>()) }
    var total by remember { mutableIntStateOf(p.comments) }
    var page by remember { mutableIntStateOf(1) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(page,retry) {
        loading=true
        error=false
        try {
            val data=result("$SITE/api/common/projects/"+p.id+"/comments?sort=new&page=$page&pageSize=10")
            val batch=parseComments(data.getJSONArray("lists"))
            list=(list+batch).distinctBy { it.id }
            total=data.optInt("all",list.size)
            more=page<data.optInt("totalPage",1) && batch.isNotEmpty()
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { error=true }
        finally { loading=false }
    }
    ModalBottomSheet(onDismissRequest=dismiss,containerColor=White,contentColor=Ink,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f)) {
            Row(Modifier.fillMaxWidth().padding(start=18.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("项目评论  $total",fontSize=18.sp,fontWeight=FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Tool(Icons.Rounded.Close,"关闭评论",size=21,onClick=dismiss)
            }
            HorizontalDivider(color=Line)
            LazyColumn(Modifier.fillMaxWidth().weight(1f),contentPadding=PaddingValues(horizontal=16.dp,vertical=6.dp)) {
                items(list,key={it.id}) {
                    CommentRow(it,authorId)
                    HorizontalDivider(color=Line)
                }
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical=18.dp),contentAlignment=Alignment.Center) {
                        when {
                            loading -> CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)
                            error -> TextButton({retry++}) { Text("加载失败，点此重试") }
                            more -> TextButton({page++}) { Text("加载更多评论") }
                            else -> Text(if(list.isEmpty()) "还没有评论" else "已显示全部评论",fontSize=13.sp,color=Muted)
                        }
                    }
                }
            }
        }
    }
}
