package app.banjian.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import org.json.JSONObject

data class Creator(val id:String,val name:String,val handle:String,val avatar:String,val team:Boolean) {
    fun record() = JSONObject().put("uuid",id).put("nickname",name).put("username",handle)
        .put("avatar",avatar).put("team",team)
    suspend fun works(page:Int,size:Int):JSONObject {
        val group=if(team) "teams" else "users"
        return result("$SITE/api/$group/$id/projects?page=$page&pageSize=$size&status=publish&origin=all&public=true&sort=new")
    }
}

fun creatorOf(owner:JSONObject?):Creator? {
    if(owner==null || !owner.str("uuid").matches(Regex("[a-fA-F0-9]{32}"))) return null
    val handle=owner.str("username")
    return Creator(owner.str("uuid"),owner.str("nickname").ifBlank { handle },handle,
        imageUrl(owner.str("avatar"),144),owner.optBoolean("team"))
}

@Composable
fun FollowButton(vm:Reader,author:Creator) {
    val active=vm.following.any { it.id==author.id }
    Box(Modifier.height(44.dp).clip(CircleShape).clickable { vm.follow(author) },
        contentAlignment=Alignment.Center) {
        Text(if(active) "已关注" else "＋ 关注",
            Modifier.background(if(active) Mist else Green,CircleShape).padding(horizontal=14.dp,vertical=7.dp),
            fontWeight=FontWeight.SemiBold,color=if(active) Muted else White,fontSize=13.sp,lineHeight=18.sp)
    }
}

@Composable
private fun WorkGrid(vm:Reader,state:LazyStaggeredGridState,posts:List<Project>,open:(Project)->Unit,
                     footer:@Composable () -> Unit) {
    LazyVerticalStaggeredGrid(columns=StaggeredGridCells.Fixed(if(vm.single) 1 else 2),state=state,
        contentPadding=PaddingValues(10.dp),verticalItemSpacing=10.dp,
        horizontalArrangement=Arrangement.spacedBy(10.dp),modifier=Modifier.fillMaxSize().background(Mist)) {
        items(posts,key={it.id}) { p ->
            ProjectCard(p,vm.single,vm.saved.any { it.id==p.id },{open(p)},{vm.bookmark(p)})
        }
        item(span=StaggeredGridItemSpan.FullLine) {
            Box(Modifier.fillMaxWidth().padding(vertical=16.dp),contentAlignment=Alignment.Center) { footer() }
        }
    }
}

@Composable
fun AuthorPage(vm:Reader,author:Creator) {
    BackHandler { vm.profile=null }
    val state=rememberLazyStaggeredGridState()
    var posts by remember { mutableStateOf(emptyList<Project>()) }
    var page by remember { mutableIntStateOf(1) }
    var total by remember { mutableIntStateOf(-1) }
    var more by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(page,retry) {
        loading=true
        failed=false
        try {
            val data=author.works(page,12)
            val batch=decodeProjects(data.getJSONArray("lists"))
            total=data.optInt("total",batch.size)
            posts=(posts+batch).distinctBy { it.id }
            more=page<data.optInt("totalPage",1) && batch.isNotEmpty()
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { failed=true }
        finally { loading=false }
    }
    Column(Modifier.fillMaxSize().background(White)) {
        Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Tool(Icons.AutoMirrored.Rounded.ArrowBack,"返回") { vm.profile=null }
            Text(if(author.team) "团队主页" else "作者主页",fontWeight=FontWeight.Bold,fontSize=17.sp)
            Spacer(Modifier.weight(1f))
            ViewMode(vm)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Photo(author.avatar,author.name,Modifier.size(60.dp).clip(CircleShape),true)
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text(author.name,fontSize=19.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(author.handle.isNotBlank()) Text("@"+author.handle,color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            FollowButton(vm,author)
        }
        Text("公开作品"+if(total>=0) "  $total" else "",Modifier.padding(18.dp,10.dp),fontWeight=FontWeight.Bold)
        WorkGrid(vm,state,posts,vm::openFromProfile) {
            when {
                failed -> TextButton({retry++}) { Text("加载失败，点此重试") }
                loading -> CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
                more -> TextButton({page++}) { Text("加载更多作品") }
                else -> Text(if(posts.isEmpty()) "暂无公开作品" else "已显示全部作品",color=Muted,fontSize=13.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowingPage(vm:Reader,state:LazyStaggeredGridState) {
    val authors=vm.following
    if(authors.isEmpty()) {
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.PeopleOutline,null,Modifier.size(48.dp),Green)
            Text("还没有关注作者",Modifier.padding(top=12.dp),fontSize=19.sp,fontWeight=FontWeight.Bold)
            Text("在项目顶部点「＋ 关注」，在这里看作者近作。",Modifier.padding(14.dp),color=Muted,fontSize=14.sp)
            Button({vm.tab=0}) { Text("逛逛广场") }
        }
        return
    }
    var posts by remember { mutableStateOf(emptyList<Project>()) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableIntStateOf(0) }
    LaunchedEffect(authors,refresh) {
        loading=true
        failed=0
        val ids=authors.map { it.id }.toSet()
        posts=posts.filter { it.creator?.id in ids }
        // 按批获取作者最近的作品，限制同时请求的数量，个别加载失败不影响其他作者。
        val collected=mutableListOf<Project>()
        for (chunk in authors.chunked(3)) {
            val groups=chunk.map { author -> async {
                try {
                    val response=author.works(1,6)
                    decodeProjects(response.getJSONArray("lists"))
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { null }
            } }.awaitAll()
            failed+=groups.count { it==null }
            collected+=groups.filterNotNull().flatten()
            if(collected.isNotEmpty()) posts=collected.distinctBy { it.id }.sortedByDescending { it.published }
        }
        if(failed==0 && collected.isEmpty()) posts=emptyList()
        loading=false
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(Modifier.fillMaxWidth().background(White),contentPadding=PaddingValues(10.dp,6.dp)) {
            items(authors,key={it.id}) { a ->
                Column(Modifier.width(77.dp).clickable { vm.viewAuthor(a) }.padding(bottom=6.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Photo(a.avatar,a.name,Modifier.size(48.dp).clip(CircleShape),true)
                    Text(a.name,Modifier.padding(top=4.dp),fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("最近发布",fontWeight=FontWeight.Bold,fontSize=15.sp)
            Spacer(Modifier.weight(1f))
            Text("每位作者最近 6 个作品",fontSize=12.sp,color=Muted)
        }
        PullToRefreshBox(isRefreshing=loading && posts.isNotEmpty(),onRefresh={refresh++},modifier=Modifier.fillMaxSize()) {
            WorkGrid(vm,state,posts,vm::open) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
                    failed>0 -> TextButton({refresh++}) { Text("$failed 位作者加载失败，点此重试") }
                    else -> Text(if(posts.isEmpty()) "暂无公开作品" else "点上方头像查看全部作品",color=Muted,fontSize=13.sp)
                }
            }
        }
    }
}
