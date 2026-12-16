package app.banjian.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch

private val cardShape = RoundedCornerShape(18.dp)
private val description = Color(0xFF536460)

@Composable
private fun Group(title:String, content:@Composable ColumnScope.()->Unit) {
    Text(title,Modifier.padding(start=5.dp,top=21.dp,bottom=8.dp),
        color=Green,fontSize=14.sp,fontWeight=FontWeight.Bold)
    Column(Modifier.fillMaxWidth().clip(cardShape).background(White),content=content)
}

@Composable
private fun Rule() {
    HorizontalDivider(Modifier.padding(start=53.dp),color=Line,thickness=.7.dp)
}

@Composable
private fun Option(icon:ImageVector,title:String,detail:String="",modifier:Modifier=Modifier,
                   trailing:@Composable ()->Unit) {
    Row(modifier.fillMaxWidth().heightIn(min=55.dp).padding(horizontal=16.dp,vertical=11.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,Modifier.size(22.dp),Green)
        Column(Modifier.weight(1f).padding(start=14.dp,end=9.dp)) {
            Text(title,fontSize=15.sp,lineHeight=21.sp,fontWeight=FontWeight.Medium)
            if(detail.isNotBlank()) Text(detail,Modifier.padding(top=3.dp),fontSize=12.sp,
                lineHeight=18.sp,color=description)
        }
        trailing()
    }
}

@Composable
private fun SwitchRow(icon:ImageVector,title:String,detail:String,on:Boolean,change:(Boolean)->Unit) {
    Option(icon,title,detail,Modifier.toggleable(value=on,role=Role.Switch,onValueChange=change)) {
        Switch(checked=on,onCheckedChange=null,colors=SwitchDefaults.colors(
            checkedTrackColor=Green,uncheckedTrackColor=Line,uncheckedBorderColor=Line,uncheckedThumbColor=Muted))
    }
}

@Composable
private fun External(icon:ImageVector,title:String,url:String,detail:String="") {
    val ctx=LocalContext.current
    Option(icon,title,detail,Modifier.clickable(role=Role.Button) { visit(ctx,url) }) {
        Icon(Icons.AutoMirrored.Outlined.OpenInNew,"外部打开",Modifier.size(18.dp),Muted)
    }
}

@Composable
fun SettingsPage(vm:Reader,scroll:ScrollState,clearHistory:()->Unit) {
    var privacy by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Mist).verticalScroll(scroll)
        .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max=620.dp).fillMaxWidth()
        .padding(horizontal=14.dp,vertical=14.dp),
        horizontalAlignment=Alignment.Start) {
        UpdateCard()
        Group("浏览偏好") {
            SwitchRow(Icons.Outlined.ViewAgenda,"单列大图","关闭后使用双列瀑布流",vm.single) { vm.toggleView() }
            Rule()
            SwitchRow(Icons.Outlined.ContentPaste,"自动打开剪贴板项目",
                "仅在前台识别链接，不保存原文",vm.autoOpen,vm::setClipboardEnabled)
        }
        Group("隐私与数据") {
            SwitchRow(Icons.Outlined.History,"记录浏览足迹","本机保留 120 条足迹和最近推荐的项目编号",vm.keepHistory,vm::changeHistory)
            Rule()
            Option(Icons.Outlined.DeleteOutline,"清空浏览足迹",modifier=Modifier.clickable(
                enabled=vm.recent.isNotEmpty() || vm.keepHistory,onClick=clearHistory)) {
                Text(if(vm.recent.isEmpty()) (if(vm.keepHistory) "含推荐记录" else "暂无记录") else "共 "+vm.recent.size+" 条",fontSize=13.sp,color=Muted)
            }
            Rule()
            Option(Icons.Outlined.PrivacyTip,"隐私与内容说明",modifier=Modifier.clickable { privacy=!privacy }) {
                Icon(if(privacy) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    if(privacy) "收起" else "展开",tint=Muted)
            }
            if(privacy) Text(
                "板见是非官方阅读器。项目、图片和评论来自嘉立创开源硬件平台，使用作品请遵守原作者的许可。\n\n"+
                "浏览时会向原站和图片服务请求内容，搜索词会发送到原站。剪贴板匹配在本机完成，只向原站请求匹配的项目路径。\n\n"+
                "关注、收藏、足迹和偏好保存在本机，卸载后清除。推荐会参考收藏、关注和近期足迹，并在本机记录最近 1200 个推荐项目编号用于去重。关闭足迹后保留已有足迹，推荐不再使用足迹，去重编号只在本次运行中保留。应用没有内置广告或第三方统计。\n\n"+
                "点击检查更新时才向 GitHub 查询最新正式版，版本比较在本机完成。打开外部链接后，适用对应服务的隐私规则。",
                Modifier.padding(start=16.dp,end=16.dp,bottom=18.dp),color=description,fontSize=13.sp,lineHeight=21.sp)
        }
        Group("关于板见") {
            External(Icons.Outlined.Code,"GitHub 项目主页",REPOSITORY,"github.com/zljlld/BoardSee")
            Rule()
            External(Icons.Outlined.NewReleases,"历史版本与更新日志","$REPOSITORY/releases")
            Rule()
            External(Icons.Outlined.Feedback,"反馈问题或建议","$REPOSITORY/issues")
            Rule()
            External(Icons.Outlined.Explore,"立创开源广场","$SITE/explore")
        }
        Text("板见  v"+BuildConfig.VERSION_NAME+"   ·   非官方开源广场阅读器",
            Modifier.align(Alignment.CenterHorizontally).padding(top=22.dp,bottom=12.dp),
            color=Muted,fontSize=12.sp)
    }
}

@Composable
private fun UpdateCard() {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var showNotes by remember { mutableStateOf(false) }
    val busy=state==UpdateState.Checking
    val release=state as? UpdateState.Release
    val newer=release!=null && release.comparison>0
    Column(Modifier.fillMaxWidth().clip(cardShape).background(Brush.linearGradient(
        listOf(Color(0xFFE1F6EE),Color(0xFFF7FFFB)))).border(1.dp,Color(0xFFD2EBE0),cardShape)
        .padding(16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(50.dp).clip(RoundedCornerShape(15.dp)).background(Green),
                contentAlignment=Alignment.Center) {
                Image(painterResource(R.drawable.logo),null,Modifier.requiredSize(76.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                Text("板见",fontSize=21.sp,fontWeight=FontWeight.Bold)
                Text("当前 v"+BuildConfig.VERSION_NAME,fontSize=13.sp,color=description)
            }
            Button(onClick={
                if (!busy) {
                    state=UpdateState.Checking
                    scope.launch {
                        val result=checkForUpdate()
                        showNotes=result is UpdateState.Release && result.comparison>0
                        state=result
                    }
                }
            },enabled=!busy,contentPadding=PaddingValues(horizontal=16.dp,vertical=9.dp)) {
                if(busy) CircularProgressIndicator(Modifier.size(16.dp).padding(end=3.dp),strokeWidth=2.dp)
                Text(when(state) {
                    UpdateState.Checking -> "检查中"
                    UpdateState.Idle -> "检查更新"
                    is UpdateState.Failure -> "重新检查"
                    else -> "再次检查"
                },fontSize=14.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        when(val result=state) {
            UpdateState.Idle -> Text("仅在点击时查询 GitHub，不会自动检查或下载。",
                color=description,fontSize=13.sp,lineHeight=19.sp)
            UpdateState.Checking -> Text("正在查询 GitHub 最新正式版…",color=description,fontSize=13.sp)
            is UpdateState.Failure -> {
                Text(result.message,color=Color(0xFF943E26),fontSize=14.sp)
                TextButton({visit(ctx,"$REPOSITORY/releases")}) { Text("查看发布记录") }
            }
            is UpdateState.Release -> {
                HorizontalDivider(color=Color(0xFFCFE6DD))
                Row(Modifier.fillMaxWidth().clickable { showNotes=!showNotes }.padding(vertical=12.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when {
                            newer -> "发现新版本 v"+result.version
                            result.comparison==0 -> "已是最新版本"
                            else -> "当前版本高于公开正式版"
                        },fontSize=16.sp,fontWeight=FontWeight.Bold,color=Green)
                        Text("GitHub  v"+result.version+if(result.date.isEmpty()) "" else "  ·  "+result.date,
                            color=description,fontSize=12.sp)
                    }
                    Text("更新内容",fontSize=13.sp,color=Green)
                    Icon(if(showNotes) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        if(showNotes) "收起" else "展开",tint=Green)
                }
                if(showNotes) Text(result.notes,Modifier.padding(bottom=10.dp),fontSize=14.sp,lineHeight=22.sp)
                if (newer || showNotes) Row(verticalAlignment=Alignment.CenterVertically) {
                    if(newer && result.apk!=null) {
                        Button({visit(ctx,result.apk)}) { Text("下载 APK") }
                        Spacer(Modifier.width(8.dp))
                    }
                    TextButton({visit(ctx,result.page)}) {
                        Text("查看发布页")
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew,null,Modifier.padding(start=4.dp).size(16.dp))
                    }
                }
            }
        }
    }
}
