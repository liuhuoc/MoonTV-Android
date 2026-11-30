package com.moontv.app.ui.navigation

import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moontv.app.R
import com.moontv.app.ui.category.CategoryRoute
import com.moontv.app.ui.detail.DetailRoute
import com.moontv.app.ui.download.DownloadRoute
import com.moontv.app.ui.home.HomeRoute
import com.moontv.app.ui.library.LibraryRoute
import com.moontv.app.ui.member.MemberRoute
import com.moontv.app.ui.player.PlayerRoute
import com.moontv.app.ui.search.SearchRoute
import com.moontv.app.ui.settings.SettingsRoute
import com.moontv.app.ui.theme.LumenMotion
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette
import com.moontv.app.ui.theme.bounceClick

object Routes {
    const val HOME = "home"
    const val CATEGORY = "category"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val DOWNLOAD = "download"
    const val MEMBER = "member"
    const val DETAIL = "detail"
    const val PLAYER = "player"
}

private data class TabItem(val route: String, val label: String, val icon: Int)

private val tabs = listOf(
    TabItem(Routes.HOME, "首页", R.drawable.ic_lumen_home),
    TabItem(Routes.CATEGORY, "分类", R.drawable.ic_lumen_category),
    TabItem(Routes.SEARCH, "搜索", R.drawable.ic_lumen_search),
    TabItem(Routes.LIBRARY, "片库", R.drawable.ic_lumen_library),
    TabItem(Routes.SETTINGS, "设置", R.drawable.ic_lumen_settings),
)

private val mainRoutes = setOf(
    Routes.HOME, Routes.CATEGORY, Routes.SEARCH, Routes.LIBRARY, Routes.SETTINGS,
)

/** 底部 Tab 之间：纯淡入淡出，避免左右滑动带来的「层级变化」错觉 */
private val tabEnter: EnterTransition = fadeIn(tween(180))
private val tabExit: ExitTransition = fadeOut(tween(120))

/** 二级页面：轻微右滑 + 淡入，退场反向 */
private val pushEnter: EnterTransition =
    fadeIn(tween(220)) + slideInHorizontally(tween(320)) { it / 10 }
private val pushExit: ExitTransition =
    fadeOut(tween(150)) + slideOutHorizontally(tween(300)) { -it / 20 }
private val popEnter: EnterTransition =
    fadeIn(tween(200)) + slideInHorizontally(tween(300)) { -it / 20 }
private val popExit: ExitTransition =
    fadeOut(tween(140)) + slideOutHorizontally(tween(260)) { it / 10 }

@Composable
fun AppNavHost(dark: Boolean = true) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    // destination.route 对带参路由是 "category?cat={cat}"，先截掉问号后再判断，
    // 否则进入分类页时底部导航会整体消失。
    val rawRoute = navBackStackEntry?.destination?.route ?: Routes.HOME
    val currentRoute = rawRoute.substringBefore("?")
    val showBottomBar = currentRoute in mainRoutes
    val p = LocalPalette.current

    Scaffold(
        containerColor = p.bg,
        // 全 App 走 edge-to-edge：Scaffold 不再代劳系统栏内边距，
        // 由底栏和每个页面自己处理，避免小米上出现「双重留白」。
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                LumenBottomBar(
                    currentRoute = currentRoute,
                    onSelect = { route ->
                        if (route != currentRoute) {
                            navController.navigate(route) {
                                popUpTo(Routes.HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
            ) {
                composable(
                    Routes.HOME,
                    enterTransition = { tabEnter },
                    exitTransition = { tabExit },
                ) {
                    HomeRoute(
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                        onOpenSearch = { q ->
                            val target = if (q.isBlank()) {
                                Routes.SEARCH
                            } else {
                                "${Routes.SEARCH}?q=${Uri.encode(q)}"
                            }
                            navController.navigate(target) { launchSingleTop = true }
                        },
                    )
                }

                composable(
                    "${Routes.CATEGORY}?cat={cat}",
                    arguments = listOf(navArgument("cat") { defaultValue = "" }),
                    enterTransition = { tabEnter },
                    exitTransition = { tabExit },
                ) { entry ->
                    CategoryRoute(
                        initialCategory = entry.arguments?.getString("cat").orEmpty(),
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                    )
                }

                composable(
                    "${Routes.SEARCH}?q={q}",
                    arguments = listOf(navArgument("q") { defaultValue = "" }),
                    enterTransition = { tabEnter },
                    exitTransition = { tabExit },
                ) { entry ->
                    SearchRoute(
                        initialQuery = entry.arguments?.getString("q").orEmpty(),
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                    )
                }

                composable(
                    Routes.LIBRARY,
                    enterTransition = { tabEnter },
                    exitTransition = { tabExit },
                ) {
                    LibraryRoute(
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                    )
                }

                composable(
                    Routes.SETTINGS,
                    enterTransition = { tabEnter },
                    exitTransition = { tabExit },
                ) {
                    SettingsRoute(
                        onOpenDownloads = { navController.navigate(Routes.DOWNLOAD) },
                        onOpenMembers = { navController.navigate(Routes.MEMBER) },
                    )
                }

                composable(
                    Routes.MEMBER,
                    enterTransition = { pushEnter },
                    exitTransition = { fadeOut(tween(0)) },
                    popEnterTransition = { popEnter },
                    popExitTransition = { popExit },
                ) {
                    MemberRoute(onBack = { navController.popBackStack() })
                }

                composable(
                    Routes.DOWNLOAD,
                    enterTransition = { pushEnter },
                    exitTransition = { fadeOut(tween(0)) },
                    popEnterTransition = { popEnter },
                    popExitTransition = { popExit },
                ) {
                    DownloadRoute(onBack = { navController.popBackStack() })
                }

                composable(
                    "${Routes.DETAIL}/{sourceKey}/{mediaId}",
                    arguments = listOf(
                        navArgument("sourceKey") { type = NavType.StringType },
                        navArgument("mediaId") { type = NavType.StringType },
                    ),
                    enterTransition = { pushEnter },
                    exitTransition = { pushExit },
                    popEnterTransition = { popEnter },
                    popExitTransition = { popExit },
                ) { entry ->
                    val sourceKey = entry.arguments?.getString("sourceKey").orEmpty()
                    val mediaId = entry.arguments?.getString("mediaId").orEmpty()
                    DetailRoute(
                        sourceKey = sourceKey,
                        mediaId = mediaId,
                        onPlay = { lineIndex, episodeIndex ->
                            navController.navigate("${Routes.PLAYER}/$sourceKey/$mediaId/$lineIndex/$episodeIndex")
                        },
                        onSwitchSource = { newSource, newId ->
                            navController.navigate("${Routes.DETAIL}/$newSource/$newId") {
                                popUpTo("${Routes.DETAIL}/{sourceKey}/{mediaId}") { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(
                    "${Routes.PLAYER}/{sourceKey}/{mediaId}/{lineIndex}/{episodeIndex}",
                    arguments = listOf(
                        navArgument("sourceKey") { type = NavType.StringType },
                        navArgument("mediaId") { type = NavType.StringType },
                        navArgument("lineIndex") { type = NavType.IntType },
                        navArgument("episodeIndex") { type = NavType.IntType },
                    ),
                    enterTransition = { fadeIn(tween(200)) },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(200)) },
                    popExitTransition = { fadeOut(tween(180)) },
                ) { entry ->
                    val args = entry.arguments!!
                    PlayerRoute(
                        sourceKey = args.getString("sourceKey").orEmpty(),
                        mediaId = args.getString("mediaId").orEmpty(),
                        lineIndex = args.getInt("lineIndex"),
                        episodeIndex = args.getInt("episodeIndex"),
                        dark = dark,
                        onBack = { navController.popBackStack() },
                        onSwitchEpisode = { newLine, newEp ->
                            navController.popBackStack()
                            navController.navigate(
                                "${Routes.PLAYER}/${args.getString("sourceKey")}/${args.getString("mediaId")}/$newLine/$newEp",
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LumenBottomBar(
    currentRoute: String,
    onSelect: (String) -> Unit,
) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surface),
    ) {
        // 顶部一条几乎看不见的分割线：比阴影干净，也比纯色块有层次
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line.copy(alpha = 0.7f)))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 7.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            tabs.forEach { tab ->
                val active = currentRoute == tab.route
                val tint by animateColorAsState(
                    targetValue = if (active) p.accent else p.textFaint,
                    animationSpec = tween(LumenMotion.FAST),
                    label = "tabTint",
                )
                val pill by animateColorAsState(
                    targetValue = if (active) p.accentWash else p.surface.copy(alpha = 0f),
                    animationSpec = tween(LumenMotion.BASE),
                    label = "tabPill",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .bounceClick {
                            if (!active) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(tab.route)
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(pill)
                            .padding(horizontal = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(tab.icon),
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        tab.label,
                        style = LumenTypography.labelSmall.copy(
                            fontSize = 10.sp,
                            letterSpacing = 0.2.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = tint,
                    )
                }
            }
        }
    }
}
