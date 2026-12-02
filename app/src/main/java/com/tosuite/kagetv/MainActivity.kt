package com.tosuite.kagetv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tosuite.kagetv.ui.BreadcrumbBar
import com.tosuite.kagetv.ui.DetailScreen
import com.tosuite.kagetv.ui.FavoritesScreen
import com.tosuite.kagetv.ui.HomeScreen
import com.tosuite.kagetv.ui.KageColors
import com.tosuite.kagetv.ui.KageTvTheme
import com.tosuite.kagetv.ui.KageViewModel
import com.tosuite.kagetv.ui.LibraryScreen
import com.tosuite.kagetv.ui.LoginScreen
import com.tosuite.kagetv.ui.PersonWorksScreen
import com.tosuite.kagetv.ui.PlayerScreen
import com.tosuite.kagetv.ui.Screen
import com.tosuite.kagetv.ui.SearchScreen
import com.tosuite.kagetv.ui.SettingsScreen
import com.tosuite.kagetv.ui.buildBreadcrumbSegments

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KageTvTheme {
                val vm: KageViewModel = viewModel()
                BackHandler(enabled = vm.backStack.size > 1 && vm.currentScreen !is Screen.Player) {
                    vm.goBack()
                }
                key(vm.langVersion) {
                    val screen = vm.currentScreen
                    val serverName = vm.cfg.currentServer()?.displayName().orEmpty()
                    val activeDetailTitle = if (screen is Screen.Detail) vm.detailItem?.name else null
                    val breadcrumbs = buildBreadcrumbSegments(serverName, vm.backStack.toList(), activeDetailTitle)

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(KageColors.Bg)
                    ) {
                        BreadcrumbBar(breadcrumbs)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            when (screen) {
                                is Screen.Login -> LoginScreen(vm, screen.editIndex)
                                is Screen.Home -> HomeScreen(vm)
                                is Screen.Library -> LibraryScreen(vm, screen.library)
                                is Screen.Detail -> DetailScreen(vm, screen.item)
                                is Screen.PersonWorks -> PersonWorksScreen(vm, screen.person)
                                is Screen.Search -> SearchScreen(vm)
                                is Screen.Favorites -> FavoritesScreen(vm)
                                is Screen.Settings -> SettingsScreen(vm)
                                is Screen.Player -> key(screen.item.id, screen.streamUrl) {
                                    PlayerScreen(vm, screen)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
