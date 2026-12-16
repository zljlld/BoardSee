package app.banjian.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.util.Locale

fun compact(n: Int): String = if (n < 10000) "$n" else String.format(Locale.CHINA,"%.1f万",n/10000f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Feed(vm: Reader, state: LazyStaggeredGridState) {
    val online = vm.tab==0
    val list = when(vm.tab) { 1 -> vm.saved; 2 -> vm.recent; else -> vm.feed }
    val ctx = LocalContext.current
    val single = vm.single
    val nearBottom by remember(state,list.size) {
        derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= list.size - 5 }
    }
    LaunchedEffect(nearBottom,online,vm.loading,vm.error,vm.end,list.size) {
        if (online && list.isNotEmpty() && nearBottom && !vm.loading && !vm.error && !vm.end) vm.fetch()
    }
    if (list.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.Center) {
            if (online && vm.loading) CircularProgressIndicator(Modifier.size(28.dp),strokeWidth=3.dp)
            else {
                val (title,sub) = when(vm.tab) {
                    1 -> "还没有收藏" to "点项目卡片右下角的书签，把灵感留在这里。"
                    2 -> if(vm.keepHistory) "暂无足迹" to "最近看过的项目会出现在这里。"
                        else "已暂停记录足迹" to "可在「设置」中重新开启。"
                    else -> if(vm.error) "未能加载项目" to "请检查网络，或稍后再试。"
                        else if (vm.query == Query()) "暂时没有新推荐" to "稍后再试，或切换到最新和高赞看看。"
                        else "没有找到相关项目" to "试试其他关键词或分类。"
                }
                Icon(when(vm.tab) {
                    1 -> Icons.Outlined.BookmarkBorder
                    2 -> Icons.Rounded.History
                    else -> if(vm.error) Icons.Outlined.CloudOff else Icons.Rounded.Search
                },null,Modifier.size(48.dp),Green)
                Text(title,Modifier.padding(top=16.dp),fontSize=19.sp,fontWeight=FontWeight.Bold)
                Text(sub,Modifier.padding(top=8.dp,bottom=18.dp),fontSize=14.sp,color=Muted)
                Button(onClick={
                    if(online && (vm.error || vm.query == Query())) vm.fetch(true)
                    else { vm.tab=0;vm.filter(Query()) }
                }) { Text(if(online && (vm.error || vm.query == Query())) "重试" else "逛逛广场") }
                if(online && vm.error) TextButton({visit(ctx,"$SITE/explore")}) { Text("在浏览器打开广场") }
            }
        }
        return
    }
    val grid: @Composable ()->Unit = {
        LazyVerticalStaggeredGrid(
            columns=StaggeredGridCells.Fixed(if(single) 1 else 2),state=state,
            contentPadding=PaddingValues(10.dp),verticalItemSpacing=10.dp,
            horizontalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.fillMaxSize()
        ) {
            if(online && vm.error && vm.page==0) item(span=StaggeredGridItemSpan.FullLine) {
                Text("正在显示缓存，点此重新加载",Modifier.fillMaxWidth().clickable { vm.fetch(true) }
                    .padding(8.dp),color=Green,fontSize=14.sp)
            }
            items(list,key={ it.id }) { p ->
                val marked = vm.saved.any { it.id==p.id }
                ProjectCard(p,single,marked,{vm.open(p)},{vm.bookmark(p)})
            }
            if(online) item(span=StaggeredGridItemSpan.FullLine) {
                Box(Modifier.fillMaxWidth().height(56.dp),contentAlignment=Alignment.Center) {
                    when {
                        vm.error -> TextButton({vm.fetch(vm.refreshing || vm.page==0)}) { Text("加载失败，点此重试") }
                        vm.end -> Text("已经到底了",color=Muted,fontSize=13.sp)
                        vm.loading -> CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)
                    }
                }
            }
        }
    }
    if(online) PullToRefreshBox(isRefreshing=vm.refreshing,onRefresh={vm.fetch(first=true,rotate=true)},
        modifier=Modifier.fillMaxSize()) { grid() }
    else grid()
}

@Composable
fun Photo(url: String, label: String, modifier: Modifier, avatar: Boolean=false) {
    val bitmap by produceState<android.graphics.Bitmap?>(null,url) { value=photo(url) }
    Box(modifier.background(if(avatar) Mint else Color(0xFFE5EDEB)),contentAlignment=Alignment.Center) {
        bitmap?.let {
            Image(it.asImageBitmap(), label,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
        } ?: if(avatar) Text(label.take(1),color=Green,fontSize=10.sp,lineHeight=12.sp) else
            Icon(Icons.Outlined.Memory,null,Modifier.size(30.dp),Color(0xFF94B5AE))
    }
}

@Composable
fun ProjectCard(p: Project,single: Boolean,marked: Boolean,open: ()->Unit,toggle: ()->Unit) {
    val gap = if(single) 14.dp else 10.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(White).clickable(onClick=open)) {
        Box {
            Photo(imageUrl(p.thumb, if(single) 1080 else 540),p.title,Modifier.fillMaxWidth().aspectRatio(1.44f))
            Row(Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(Color(0x920D191B),CircleShape).padding(horizontal=7.dp,vertical=3.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Icon(Icons.Outlined.Visibility,null,Modifier.size(13.dp),White)
                Spacer(Modifier.width(4.dp))
                Text(compact(p.views),color=White,fontSize=11.sp,lineHeight=13.sp,fontWeight=FontWeight.Medium)
            }
        }
        Text(p.title, Modifier.padding(start=gap,end=gap,top=gap),
            fontSize=if(single) 18.sp else 15.sp,lineHeight=if(single) 25.sp else 21.sp,
            maxLines=if(single) 3 else 2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
        if(single && p.intro.isNotBlank()) Text(p.intro, Modifier.padding(start=gap,end=gap,top=6.dp),
            fontSize=14.sp,lineHeight=21.sp,maxLines=3,overflow=TextOverflow.Ellipsis,color=Muted)
        Row(Modifier.fillMaxWidth().height(if(single) 54.dp else 45.dp).padding(start=gap),
            verticalAlignment=Alignment.CenterVertically) {
            Photo(p.avatar,p.author,Modifier.size(if(single) 26.dp else 20.dp).clip(CircleShape),true)
            Text(p.author,Modifier.padding(start=6.dp).weight(1f),fontSize=if(single) 13.sp else 12.sp,
                lineHeight=17.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(single) {
                Icon(Icons.Outlined.FavoriteBorder,"原站点赞",Modifier.size(16.dp),Muted)
                Text(" "+compact(p.likes),fontSize=12.sp,color=Muted)
                Spacer(Modifier.width(14.dp))
                Icon(Icons.Outlined.ChatBubbleOutline,"原站评论",Modifier.size(15.dp),Muted)
                Text(" "+compact(p.comments),fontSize=12.sp,color=Muted)
                Spacer(Modifier.width(5.dp))
            }
            SaveButton(marked,toggle)
        }
    }
}

@Composable
fun SaveButton(marked:Boolean,toggle:()->Unit) {
    Tool(if(marked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
        if(marked) "取消本地收藏" else "收藏到本机",if(marked) Green else Muted,22,toggle)
}
