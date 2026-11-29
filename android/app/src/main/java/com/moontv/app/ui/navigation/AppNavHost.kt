package com.moontv.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moontv.app.ui.detail.DetailRoute
import com.moontv.app.ui.download.DownloadRoute
import com.moontv.app.ui.player.PlayerRoute
import com.moontv.app.ui.search.SearchRoute

object Routes {
    const val SEARCH = "search"
    const val HISTORY = "history"
    const val DOWNLOAD = "download"
    const val DETAIL = "detail"
    const val PLAYER = "player"
}

@Composable
fun AppNavHost() {
    val navController = rememberNavController()
    NavHost(navController, startDestination = Routes.SEARCH) {
        composable(Routes.SEARCH) {
            SearchRoute(
                onOpenDetail = { sourceKey, id ->
                    navController.navigate("${Routes.DETAIL}/$sourceKey/$id")
                },
                onOpenDownloads = { navController.navigate(Routes.DOWNLOAD) },
            )
        }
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
            PlayerRoute(
                sourceKey = args.getString("sourceKey").orEmpty(),
                mediaId = args.getString("mediaId").orEmpty(),
                lineIndex = args.getInt("lineIndex"),
                episodeIndex = args.getInt("episodeIndex"),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.DOWNLOAD) {
            DownloadRoute(onBack = { navController.popBackStack() })
        }
    }
}
