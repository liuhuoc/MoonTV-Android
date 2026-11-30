package com.moontv.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.moontv.app.ui.player.PlayerRoute
import com.moontv.app.ui.search.SearchRoute
import com.moontv.app.ui.settings.SettingsRoute
import com.moontv.app.ui.theme.LumenTypography
import com.moontv.app.ui.theme.LocalPalette

object Routes {
    const val HOME = "home"
    const val CATEGORY = "category"
    const val SEARCH = "search"
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val HISTORY = "history"
    const val DOWNLOAD = "download"
    const val DETAIL = "detail"
    const val PLAYER = "player"
}

private data class TabItem(
    val route: String,
    val label: String,
    val icon: Int,
)

private val tabs = listOf(
    TabItem(Routes.HOME, "首页", R.drawable.ic_lumen_home),
    TabItem(Routes.CATEGORY, "分类", R.drawable.ic_lumen_category),
    TabItem(Routes.SEARCH, "搜索", R.drawable.ic_lumen_search),
    TabItem(Routes.LIBRARY, "片库", R.drawable.ic_lumen_library),
    TabItem(Routes.SETTINGS, "设置", R.drawable.ic_lumen_settings),
)

private val mainRoutes = setOf(Routes.HOME, Routes.CATEGORY, Routes.SEARCH, Routes.LIBRARY, Routes.SETTINGS)

@Composable
fun AppNavHost() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: Routes.HOME
    val showBottomBar = currentRoute in mainRoutes
    val p = LocalPalette.current

    Scaffold(
        containerColor = p.Night,
        bottomBar = {
            if (showBottomBar) {
                LumenBottomBar(
                    currentRoute = currentRoute,
                    onSelect = { route ->
                        navController.navigate(route) {
                            popUpTo(Routes.HOME) { inclusive = false }
                            launchSingleTop = true
                        }
                    },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            NavHost(navController, startDestination = Routes.HOME) {
                composable(Routes.HOME) {
                    HomeRoute(
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                        onOpenCategory = { cat ->
                            navController.navigate("${Routes.CATEGORY}?cat=$cat")
                        },
                    )
                }
                composable(
                    "${Routes.CATEGORY}?cat={cat}",
                    arguments = listOf(navArgument("cat") { defaultValue = "" }),
                ) { entry ->
                    CategoryRoute(
                        initialCategory = entry.arguments?.getString("cat").orEmpty(),
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                    )
                }
                composable(Routes.SEARCH) {
                    SearchRoute(
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                        onOpenDownloads = { navController.navigate(Routes.DOWNLOAD) },
                    )
                }
                composable(Routes.LIBRARY) {
                    LibraryRoute(
                        onOpenDetail = { sourceKey, id ->
                            navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                        },
                    )
                }
                composable(Routes.SETTINGS) { SettingsRoute() }
                composable(Routes.DOWNLOAD) { DownloadRoute() }
                composable(
                    "${Routes.DETAIL}/{sourceKey}/{mediaId}",
                    arguments = listOf(
                        navArgument("sourceKey") { type = NavType.StringType },
                        navArgument("mediaId") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val sourceKey = entry.arguments?.getString("sourceKey").orEmpty()
                    val mediaId = entry.arguments?.getString("mediaId").orEmpty()
                    DetailRoute(
                        sourceKey = sourceKey,
                        mediaId = mediaId,
                        onPlay = { lineIndex, episodeIndex ->
                            navController.navigate("${Routes.PLAYER}/$sourceKey/$mediaId/$lineIndex/$episodeIndex")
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
                ) { entry ->
                    val args = entry.arguments!!
                    val sk = args.getString("sourceKey").orEmpty()
                    val mid = args.getString("mediaId").orEmpty()
                    val li = args.getInt("lineIndex")
                    val ei = args.getInt("episodeIndex")
                    PlayerRoute(
                        sourceKey = sk,
                        mediaId = mid,
                        lineIndex = li,
                        episodeIndex = ei,
                        onBack = { navController.popBackStack() },
                        onSwitchEpisode = { newLine, newEp ->
                            navController.popBackStack()
                            navController.navigate("${Routes.PLAYER}/$sk/$mid/$newLine/$newEp")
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
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.Surface)
            .border(1.dp, p.Border.copy(alpha = 0.5f), androidx.compose.ui.graphics.RectangleShape),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        ) {
            tabs.forEach { tab ->
                val active = currentRoute == tab.route || (tab.route == Routes.CATEGORY && currentRoute.startsWith(Routes.CATEGORY))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                        ) { onSelect(tab.route) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) p.MoonGold.copy(alpha = 0.15f) else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(tab.icon),
                            contentDescription = tab.label,
                            tint = if (active) p.MoonGold else p.TextMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        tab.label,
                        style = LumenTypography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (active) p.MoonGold else p.TextMuted,
                    )
                }
            }
        }
    }
}
