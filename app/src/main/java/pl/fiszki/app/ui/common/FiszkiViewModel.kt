package pl.fiszki.app.ui.common

import androidx.compose.runtime.Composable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pl.fiszki.app.AppContainer
import pl.fiszki.app.FiszkiApplication

/**
 * A screen ViewModel built from the [AppContainer]. The [SavedStateHandle] carries the navigation
 * route arguments (read them with `handle.toRoute<XRoute>()`) and survives process death.
 *
 * `val vm = fiszkiViewModel { container, handle -> HomeViewModel(container, handle) }`
 */
@Composable
inline fun <reified VM : ViewModel> fiszkiViewModel(
    key: String? = null,
    crossinline create: (container: AppContainer, handle: SavedStateHandle) -> VM,
): VM = viewModel(
    key = key,
    factory = viewModelFactory {
        initializer {
            val app = this[APPLICATION_KEY] as FiszkiApplication
            create(app.container, createSavedStateHandle())
        }
    },
)
