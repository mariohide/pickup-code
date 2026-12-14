package app.pickup.ui.pickup

import android.content.Context
import android.content.Intent
import android.net.Uri

private const val TAOBAO_PACKAGE = "com.taobao.taobao"

/**
 * 淘宝首页图标「菜鸟驿站」打开的取件页，在里面点亮灯（spec pickup_list.md §4.1）。
 * 直接打开链接会跳过启动页的开屏广告；经 tbopen 跳转反而要过启动页（淘宝 10.68 实测，2026-11-03）
 */
private const val TAOBAO_PICKUP_URI =
    "https://pages-fast.m.taobao.com/wow/z/uniapp/1100731/last-mile-fe/m-end-pickup-platform/home" +
        "?forceThemis=true&skeleton=true&x-ssr=true"

/** 淘宝首页，取件页的链接失效时退回到这里，同样跳过开屏广告 */
private const val TAOBAO_HOME_URI = "taobao://m.taobao.com/index.htm"

/** 打开淘宝里的取件页；依次退回淘宝首页、从启动页打开，没装淘宝返回 false */
internal fun Context.openTaobaoPickup(): Boolean {
    val intent = listOf(TAOBAO_PICKUP_URI, TAOBAO_HOME_URI)
        .map { Intent(Intent.ACTION_VIEW, Uri.parse(it)).setPackage(TAOBAO_PACKAGE) }
        .firstOrNull { it.resolveActivity(packageManager) != null }
        ?: packageManager.getLaunchIntentForPackage(TAOBAO_PACKAGE)
        ?: return false
    startActivity(intent)
    return true
}
