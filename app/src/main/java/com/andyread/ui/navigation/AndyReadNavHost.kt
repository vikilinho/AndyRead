package com.andyread.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.andyread.di.AppContainer
import com.andyread.ui.library.BookshelfScreen
import com.andyread.ui.library.LibraryViewModel
import com.andyread.ui.reader.ReaderScreen
import com.andyread.ui.reader.ReaderViewModel

object AndyReadRoutes {
    const val LIBRARY = "library"
    const val BOOK_ID_ARG = "bookId"
    const val READER_PATTERN = "reader/{$BOOK_ID_ARG}"

    fun reader(bookId: String): String = "reader/${Uri.encode(bookId)}"
}

@Composable
fun AndyReadNavHost(
    container: AppContainer
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = AndyReadRoutes.LIBRARY
    ) {
        composable(route = AndyReadRoutes.LIBRARY) {
            val libraryViewModel: LibraryViewModel = viewModel(
                factory = LibraryViewModel.provideFactory(container)
            )
            BookshelfScreen(
                viewModel = libraryViewModel,
                onOpenBook = { bookId ->
                    navController.navigate(AndyReadRoutes.reader(bookId))
                }
            )
        }

        composable(
            route = AndyReadRoutes.READER_PATTERN,
            arguments = listOf(
                navArgument(AndyReadRoutes.BOOK_ID_ARG) {
                    type = NavType.StringType
                }
            )
        ) { backStackEntry ->
            val rawBookId = backStackEntry.arguments?.getString(AndyReadRoutes.BOOK_ID_ARG)
                ?: return@composable
            val bookId = Uri.decode(rawBookId)
            val readerViewModel: ReaderViewModel = viewModel(
                key = "reader_$bookId",
                factory = ReaderViewModel.provideFactory(
                    bookId = bookId,
                    container = container
                )
            )
            ReaderScreen(
                viewModel = readerViewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
