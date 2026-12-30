package com.openscan.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.openscan.app.ui.screens.camera.CameraScreen
import com.openscan.app.ui.screens.crop.CropScreen
import com.openscan.app.ui.screens.editor.EditorScreen
import com.openscan.app.ui.screens.editor.SessionViewModel
import com.openscan.app.ui.screens.history.HistoryScreen
import com.openscan.app.ui.screens.history.HistoryViewModel
import com.openscan.app.ui.screens.home.HomeScreen
import com.openscan.app.ui.screens.organizer.OrganizerScreen
import com.openscan.app.ui.screens.preview.PdfPreviewScreen

object Routes {
    const val HOME = "home"
    const val CAMERA = "camera"
    const val EDITOR = "editor"
    const val ORGANIZER = "organizer"
    const val PDF_PREVIEW = "pdf_preview"
    const val HISTORY = "history"
    const val CROP = "crop/{pageId}"
    fun crop(pageId: String) = "crop/$pageId"
}

/** Vuelve al editor si ya está en la pila (p. ej. cámara abierta desde el editor); si no, lo abre. */
private fun NavHostController.goToEditor() {
    if (!popBackStack(Routes.EDITOR, inclusive = false)) {
        navigate(Routes.EDITOR) { launchSingleTop = true }
    }
}

@Composable
fun OpenScanNavHost(
    session: SessionViewModel,
    history: HistoryViewModel,
    nav: NavHostController = rememberNavController()
) {
    val documents by history.documents.collectAsStateWithLifecycle()
    val sessionState by session.state.collectAsStateWithLifecycle()

    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                documentCount = documents?.size ?: 0,
                isImporting = sessionState.isImporting,
                message = sessionState.message,
                onConsumeMessage = session::consumeMessage,
                onScan = { nav.navigate(Routes.CAMERA) { launchSingleTop = true } },
                onImport = { uris -> session.importUris(uris) { added -> if (added > 0) nav.goToEditor() } },
                onOpenHistory = { nav.navigate(Routes.HISTORY) { launchSingleTop = true } }
            )
        }
        composable(Routes.CAMERA) {
            CameraScreen(
                vm = session,
                onDone = { nav.goToEditor() },
                onClose = { nav.popBackStack() }
            )
        }
        composable(Routes.EDITOR) {
            EditorScreen(
                vm = session,
                onBack = { nav.popBackStack() },
                onCrop = { id -> nav.navigate(Routes.crop(id)) { launchSingleTop = true } },
                onAddFromCamera = { nav.navigate(Routes.CAMERA) { launchSingleTop = true } },
                onOpenOrganizer = { nav.navigate(Routes.ORGANIZER) { launchSingleTop = true } },
                onOpenPreview = { nav.navigate(Routes.PDF_PREVIEW) { launchSingleTop = true } },
                onFinished = {
                    nav.navigate(Routes.HOME) {
                        popUpTo(Routes.HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            )
        }
        composable(Routes.ORGANIZER) {
            OrganizerScreen(
                vm = session,
                onBack = { nav.popBackStack() },
                onPreviewPdf = { nav.navigate(Routes.PDF_PREVIEW) { launchSingleTop = true } }
            )
        }
        composable(Routes.PDF_PREVIEW) {
            PdfPreviewScreen(
                vm = session,
                onBackToOrganizer = {
                    if (!nav.popBackStack(Routes.ORGANIZER, inclusive = false)) {
                        nav.navigate(Routes.ORGANIZER) { launchSingleTop = true }
                    }
                },
                onFinished = {
                    nav.navigate(Routes.HOME) {
                        popUpTo(Routes.HOME) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            )
        }
        composable(
            route = Routes.CROP,
            arguments = listOf(navArgument("pageId") { type = NavType.StringType })
        ) { entry ->
            CropScreen(
                pageId = entry.arguments?.getString("pageId").orEmpty(),
                vm = session,
                onBack = { nav.popBackStack() }
            )
        }
        composable(Routes.HISTORY) {
            HistoryScreen(vm = history, onBack = { nav.popBackStack() })
        }
    }
}
