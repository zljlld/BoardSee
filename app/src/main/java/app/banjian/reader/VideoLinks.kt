package app.banjian.reader

import android.content.Context
import android.content.Intent
import android.net.Uri

// 仅把 B 站域名交给哔哩哔哩。网页 URL 可保留分 P、时间和短链参数。
private val packages=listOf("tv.danmaku.bili","com.bilibili.app.in","tv.danmaku.bilibilihd")
private val videoCode=Regex("""(?i)(BV[a-z0-9]{10}|av[0-9]+)""")

internal fun biliUrl(source:String):Uri? {
    val uri=Uri.parse(if(source.startsWith("//")) "https:$source" else source)
    val host=uri.host?.lowercase() ?: return null
    if(uri.scheme !in listOf("https","http") || uri.userInfo!=null) return null
    if(host=="player.bilibili.com") {
        val code=uri.getQueryParameter("bvid") ?: uri.getQueryParameter("aid")?.let { "av$it" } ?: return null
        if (!videoCode.matches(code)) return null
        val page=uri.getQueryParameter("page")?.toIntOrNull() ?: 1
        return Uri.parse("https://www.bilibili.com/video/$code?p=$page")
    }
    if(host!="b23.tv" && host!="bilibili.com" && !host.endsWith(".bilibili.com")) return null
    return uri.buildUpon().scheme("https").build()
}

internal fun openArticleUrl(ctx:Context,source:String) {
    val url=biliUrl(source) ?: return visit(ctx,source)
    val code=url.pathSegments.let { if(it.firstOrNull()=="video") it.getOrNull(1) else null }
    val targets=mutableListOf(url)
    if(code!=null && videoCode.matches(code)) {
        val id=if(code.startsWith("av",true)) code.drop(2) else code
        val app=Uri.parse("bilibili://video/$id").buildUpon()
        for(key in listOf("p","t")) url.getQueryParameter(key)?.toIntOrNull()?.let { app.appendQueryParameter(key,it.toString()) }
        targets+=app.build()
    }
    for(pkg in packages) for(target in targets) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW,target).setPackage(pkg))
            return
        } catch(_:android.content.ActivityNotFoundException) {
            // 尝试客户端支持的其他链接格式。
        } catch(_:SecurityException) {
            // 系统可能限制跨应用跳转。
        }
    }
    visit(ctx,url.toString())
}
