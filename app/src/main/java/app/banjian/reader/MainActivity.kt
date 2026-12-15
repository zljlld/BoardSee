package app.banjian.reader

import android.os.Bundle
import android.content.Intent
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

val Green = Color(0xFF007E69)
val Ink = Color(0xFF182322)
val Muted = Color(0xFF687573)
val Mist = Color(0xFFF2F5F4)
val Mint = Color(0xFFE0F5EC)
val White = Color.White
val Line = Color(0xFFE6EBE9)

fun visit(context: Context, url: String) {
    val uri = Uri.parse(url)
    if (uri.scheme != "https" && uri.scheme != "http") return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: Exception) { Toast.makeText(context,"找不到浏览器",Toast.LENGTH_SHORT).show() }
}

class MainActivity: ComponentActivity() {
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java) }
    private lateinit var vm: Reader
    private var active = false
    private val onCopy = ClipboardManager.OnPrimaryClipChangedListener { checkClipboard() }

    override fun onResume() {
        super.onResume()
        active = true
        clipboard.addPrimaryClipChangedListener(onCopy)
        checkClipboard()
    }

    override fun onPause() {
        active = false
        clipboard.removePrimaryClipChangedListener(onCopy)
        vm.cancelLink()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) checkClipboard()
    }

    private fun checkClipboard() {
        if (!active || !hasWindowFocus() || !vm.autoOpen) return
        try {
            val description = clipboard.primaryClipDescription ?: return
            val stamp = description.timestamp
            if (vm.alreadyHandled(stamp)) return
            if (description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
                vm.handleLink(null,stamp)
                return
            }
            // 只读取直接提供的文字或网址，不访问剪贴板内的文件和内容提供器。
            val clip = clipboard.primaryClip ?: return
            if (clip.itemCount == 0) return
            val item = clip.getItemAt(0)
            val text = item.text ?: item.uri?.toString().orEmpty()
            vm.handleLink(projectPath(text), stamp)
        } catch (_: SecurityException) {
            // 部分系统允许用户单独拒绝剪贴板访问，保留正常浏览功能。
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm = ViewModelProvider(this)[Reader::class.java]
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary=Green, onSurface=Ink, surface=White,
                surfaceContainerHigh=White, background=White, onBackground=Ink)) {
                CompositionLocalProvider(LocalContentColor provides Ink) {
                    Box(Modifier.fillMaxSize().background(White).safeDrawingPadding()) {
                        Home(vm)
                        vm.selected?.let { project -> key(project.id) { Article(vm,project) { vm.selected=null } } }
                        vm.profile?.let { author -> key(author.id) { AuthorPage(vm,author) } }
                        vm.profilePost?.let { project -> key(project.id) { Article(vm,project) { vm.profilePost=null } } }
                        if (vm.resolving) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            BackHandler { vm.cancelLink() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Tool(icon: ImageVector, desc: String, tint: Color = Ink, size: Int = 24, onClick: () -> Unit) {
    IconButton(onClick=onClick,modifier=Modifier.size(44.dp)) {
        Icon(icon, desc, Modifier.size(size.dp), tint=tint)
    }
}

@Composable
fun Brand() {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(Green),contentAlignment=Alignment.Center) {
            Image(painterResource(R.drawable.logo),null,Modifier.requiredSize(46.dp))
        }
        Spacer(Modifier.width(7.dp))
        Text("板见", fontSize=21.sp,fontWeight=FontWeight.Black,letterSpacing=0.4.sp)
    }
}

@Composable
fun Home(vm: Reader) {
    var searching by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val labels = listOf("发现","收藏","足迹","关注")
    val states = labels.map { androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState() }
    val scope = rememberCoroutineScope()
    val top = { scope.launch { states[vm.tab].scrollToItem(0) } }
    val q = vm.query
    fun change(next: Query) {
        vm.filter(next)
        top()
    }
    BackHandler(vm.selected == null && (searching || vm.tab != 0 || q != Query())) {
        when {
            searching -> searching = false
            vm.tab != 0 -> vm.tab = 0
            else -> change(Query())
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (vm.tab == 0) {
            if (searching) SearchBar(q.search) {
                searching = false
                if (it != null) change(Query(search = it))
            } else {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(start=15.dp,end=6.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.clickable { about=true }) { Brand() }
                    Spacer(Modifier.weight(1f))
                    sorts.keys.forEach { title ->
                        val active = title == q.sort
                        Box(Modifier.width(55.dp).fillMaxHeight()
                            .clickable { if (active) top() else change(q.copy(sort=title)) },
                            contentAlignment=Alignment.Center) {
                            Text(title, color=if(active) Ink else Muted,
                                fontWeight=if(active) FontWeight.Bold else FontWeight.Normal,
                                fontSize=if(active) 18.sp else 16.sp)
                            if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom=7.dp)
                                .size(22.dp,3.dp).background(Green,CircleShape))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Tool(Icons.Rounded.Search,"搜索项目",size=27) { searching=true }
                }
            }
            Row(Modifier.fillMaxWidth().height(49.dp).padding(end=5.dp,bottom=5.dp),
                verticalAlignment=Alignment.CenterVertically) {
                if (q.search.isNotBlank()) {
                    Row(Modifier.padding(start=13.dp).weight(1f).height(34.dp).clip(CircleShape)
                        .background(Mint).clickable { searching=true }.padding(start=13.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search,null,Modifier.size(17.dp),Green)
                        Text(q.search, Modifier.padding(start=6.dp).weight(1f),maxLines=1,color=Green,fontSize=14.sp)
                        Tool(Icons.Rounded.Close,"清除搜索",Green,18) { searching=false; change(Query()) }
                    }
                } else {
                    val row = rememberLazyListState()
                    LaunchedEffect(q.topic) {
                        val index=topics.keys.indexOf(q.topic)
                        if(index==0) row.scrollToItem(0)
                        else if(row.layoutInfo.visibleItemsInfo.none { it.index==index && it.offset>=0 &&
                                it.offset+it.size<=row.layoutInfo.viewportEndOffset }) {
                            row.animateScrollToItem((index-1).coerceAtLeast(0))
                        }
                    }
                    LazyRow(Modifier.weight(1f),state=row,contentPadding=PaddingValues(horizontal=13.dp),
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        items(topics.keys.toList()) { topic ->
                            val active = topic == q.topic
                            Text(topic,Modifier.clip(CircleShape).background(if(active) Green else Mist)
                                .clickable { change(q.copy(topic=topic)) }
                                .padding(horizontal=15.dp,vertical=7.dp),color=if(active) White else Ink,
                                fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium)
                        }
                    }
                }
                ViewMode(vm)
            }
        } else if (vm.tab == 3) {
            Row(Modifier.fillMaxWidth().height(58.dp).padding(start=17.dp,end=6.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text("关注",fontSize=22.sp,fontWeight=FontWeight.Bold)
                Text("  " + vm.following.size, fontSize=15.sp,color=Muted)
                Spacer(Modifier.weight(1f))
                ViewMode(vm)
            }
        } else {
            Row(Modifier.fillMaxWidth().height(62.dp).padding(start=17.dp,end=6.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(if(vm.tab==1) "我的收藏" else "浏览足迹",fontSize=22.sp,fontWeight=FontWeight.Bold)
                Text("  " + (if (vm.tab == 1) vm.saved.size else vm.recent.size),fontSize=15.sp,color=Muted)
                Spacer(Modifier.weight(1f))
                if(vm.tab==2 && vm.recent.isNotEmpty()) Tool(Icons.Outlined.DeleteSweep,"清空足迹") { confirm=true }
                ViewMode(vm)
            }
        }
        Box(Modifier.weight(1f).background(Mist)) {
            if (vm.tab==3) FollowingPage(vm,states[3]) else Feed(vm, states[vm.tab])
        }
        HorizontalDivider(color=Line,thickness=0.6.dp)
        Row(Modifier.fillMaxWidth().height(60.dp)) {
            listOf(0,3,1,2).forEach { i ->
                val name = labels[i]
                val active = vm.tab == i
                val icon = when(i) {
                    0 -> if(active) Icons.Rounded.Explore else Icons.Outlined.Explore
                    1 -> if(active) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder
                    3 -> if(active) Icons.Rounded.People else Icons.Outlined.PeopleOutline
                    else -> Icons.Rounded.History
                }
                Column(Modifier.weight(1f).fillMaxHeight().clickable {
                    searching=false
                    if(active) top() else vm.tab=i
                },horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Icon(icon,null,Modifier.size(24.dp),tint=if(active) Green else Muted)
                    Text(name,Modifier.padding(top=2.dp),fontSize=11.sp,lineHeight=15.sp,
                        color=if(active) Green else Muted,fontWeight=if(active) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
    if (about) AlertDialog(onDismissRequest={about=false},title={ Brand() },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("板见 1.2  ·  非官方阅读器")
            Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("自动打开剪贴板项目", Modifier.weight(1f), fontWeight=FontWeight.Bold)
                Switch(checked=vm.autoOpen,onCheckedChange=vm::setClipboardEnabled)
            }
            Text("仅在前台识别立创项目链接。只向原站请求项目路径，不保存剪贴板原文。",color=Muted,fontSize=13.sp)
            HorizontalDivider(Modifier.padding(vertical=14.dp),color=Line)
            Text("项目内容来自嘉立创开源硬件平台，版权和许可归原作者。搜索词会发送到原站。关注、收藏和最近 120 条足迹仅存本机，卸载后清除。")
        }
    },confirmButton={ TextButton({about=false;visit(ctx,"$SITE/explore")}) { Text("打开开源广场") } },
        dismissButton={ TextButton({about=false}) { Text("关闭") } })
    if (confirm) AlertDialog(onDismissRequest={confirm=false},title={Text("清空浏览足迹？")},
        text={Text("已收藏的项目会保留。")},confirmButton={
            TextButton({vm.clearHistory();confirm=false}) { Text("清空") }
        },dismissButton={ TextButton({confirm=false}) { Text("取消") } })
}

@Composable
fun ViewMode(vm: Reader) {
    val icon = if(vm.single) Icons.Outlined.GridView else Icons.Outlined.ViewAgenda
    Tool(icon,if(vm.single) "切换双列" else "切换单列",size=21) { vm.toggleView() }
}

@Composable
fun SearchBar(initial: String, done: (String?)->Unit) {
    var term by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal=6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Tool(Icons.Rounded.Close,"关闭搜索") { done(null) }
        BasicTextField(term, { term=it.take(80) },Modifier.weight(1f).focusRequester(focus),
            singleLine=true,textStyle=TextStyle(fontSize=16.sp,color=Ink),
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={done(term.trim())}),
            decorationBox={ content ->
                Box(Modifier.fillMaxWidth().background(Mist,CircleShape).padding(horizontal=16.dp,vertical=10.dp)) {
                    if(term.isEmpty()) Text("搜索项目，如 ESP32",color=Muted,fontSize=15.sp)
                    content()
                }
            })
        TextButton({ done(term.trim()) }) { Text("搜索",fontSize=15.sp) }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}
