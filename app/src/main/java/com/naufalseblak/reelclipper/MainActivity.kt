package com.naufalseblak.reelclipper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.naufalseblak.reelclipper.ui.AppViewModel
import com.naufalseblak.reelclipper.ui.EditorScreen
import com.naufalseblak.reelclipper.ui.HomeScreen
import com.naufalseblak.reelclipper.ui.SettingsScreen
import com.naufalseblak.reelclipper.ui.ViralScreen
import com.naufalseblak.reelclipper.ui.theme.ReelClipperTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ReelClipperTheme {
                val navController = rememberNavController()
                Scaffold { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = "home",
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable("home") {
                            HomeScreen(
                                viewModel = viewModel,
                                onOpenEditor = { navController.navigate("editor") },
                                onOpenViral = { navController.navigate("viral") },
                                onOpenSettings = { navController.navigate("settings") }
                            )
                        }
                        composable("editor") {
                            EditorScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() },
                                onOpenSettings = { navController.navigate("settings") }
                            )
                        }
                        composable("settings") {
                            SettingsScreen(
                                viewModel = viewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("viral") {
                            ViralScreen(
                                viewModel = viewModel,
                                onPreviewCandidate = { candidate ->
                                    viewModel.requestPreview(candidate.startMs, candidate.endMs)
                                    navController.navigate("editor")
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshClips(this)
        viewModel.refreshGeminiKey(this)
    }
}
