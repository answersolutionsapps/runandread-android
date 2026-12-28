package com.answersolutions.runandread.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.answersolutions.runandread.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NavigationViewModel @Inject constructor() : ViewModel() {
    private val _navigationEvents = MutableSharedFlow<NavigationCommand>()
    val navigationEvents: SharedFlow<NavigationCommand> = _navigationEvents.asSharedFlow()

    fun resetAndNavigateTo(screen: Screen) {
        viewModelScope.launch {
            _navigationEvents.emit(NavigationCommand.ResetAndNavigate(screen))
        }
    }

    fun navigateTo(screen: Screen) {
        viewModelScope.launch {
            _navigationEvents.emit(NavigationCommand.Navigate(screen))
        }
    }

    fun popBack() {
        viewModelScope.launch {
            _navigationEvents.emit(NavigationCommand.Back)
        }
    }
}

sealed class NavigationCommand {
    data class Navigate(val screen: Screen) : NavigationCommand()
    data object Back : NavigationCommand()
    data class ResetAndNavigate(val screen: Screen) : NavigationCommand()
}

fun NavController.execute(command: NavigationCommand) {
    when (command) {
        is NavigationCommand.Navigate -> navigate(command.screen.route) {
            // The splash is shown once: leaving it removes it from the back stack, so the
            // system back button never returns to it.
            if (currentDestination?.route == Screen.Splash.route) {
                popUpTo(Screen.Splash.route) { inclusive = true }
            }
        }

        is NavigationCommand.Back -> popBackStack()
        is NavigationCommand.ResetAndNavigate -> navigate(command.screen.route) {
            popUpTo(graph.id) { inclusive = true }
        }
    }
}
