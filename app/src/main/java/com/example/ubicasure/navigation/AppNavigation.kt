package com.example.ubicasure.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.createGraph
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.ubicasure.screens.ChatScreen
import com.example.ubicasure.screens.EditProfileScreen
import com.example.ubicasure.screens.EmergencyContactsScreen
import com.example.ubicasure.screens.Login.ForgotPasswordScreen
import com.example.ubicasure.screens.Login.LoginScreen
import com.example.ubicasure.screens.Login.LoginViewModel
import com.example.ubicasure.screens.Login.RegisterScreen
import com.example.ubicasure.screens.MapScreen
import com.example.ubicasure.screens.MessagesScreen
import com.example.ubicasure.screens.SettingsScreen
import com.example.ubicasure.viewModels.SettingsViewModel

@Composable
fun AppNavigation(
    navController: NavHostController,
    usuario: String,
    viewModel: LoginViewModel,
    signOut: () -> Unit
) {
    val authenticated = usuario.isNotBlank() && usuario != "sin usuario"
    val startDestination = remember { if (authenticated) "map" else "login" }
    val authRoutes = remember { setOf("login", "register", "forgotPassword") }
    val settingsViewModel: SettingsViewModel = composeViewModel()
    val sessionActive = rememberUpdatedState(authenticated)
    val sessionUser = rememberUpdatedState(usuario)
    val signOutAction = rememberUpdatedState(signOut)

    // El grafo conserva su identidad cuando cambia el usuario. Sus pantallas
    // leen el estado actual sin reconstruir las entradas que están saliendo.
    val graph = remember(navController, viewModel, settingsViewModel, startDestination) {
        navController.createGraph(startDestination = startDestination) {

            composable("login") {
                LoginScreen(
                    viewModel,
                    // La navegación se realiza al cambiar el estado de sesión.
                    onLoginSuccess = {},
                    onNavigateToRegister = {
                        navController.navigate("register")
                    },
                    onNavigateToForgotPassword = {
                        navController.navigate("forgotPassword")
                    }
                )
            }

            composable("register") {
                RegisterScreen(navController = navController)
            }

            composable("forgotPassword") {
                ForgotPasswordScreen(navController = navController)
            }

            composable("map") {
                if (sessionActive.value) {
                    MapScreen(
                        navController = navController,
                        usuario = sessionUser.value,
                        settingsViewModel = settingsViewModel,
                        senderName = viewModel.userProfile.collectAsState().value?.fullName
                    )
                }
            }

            composable("settings") {
                if (sessionActive.value) {
                    SettingsScreen(
                        navController = navController,
                        settingsViewModel = settingsViewModel,
                        signOut = { signOutAction.value() }
                    )
                }
            }

            composable("emergencyContacts") {
                if (sessionActive.value) EmergencyContactsScreen(navController = navController)
            }

            composable("editProfile") {
                if (sessionActive.value) {
                    EditProfileScreen(
                        navController = navController,
                        loginViewModel = viewModel
                    )
                }
            }

            composable("chat") {
                if (sessionActive.value) ChatScreen(navController, sessionUser.value)
            }

            composable(
                ChatNavigation.MESSAGES_ROUTE,
                arguments = listOf(
                    navArgument("chatId") { type = NavType.StringType },
                    navArgument("usuario") { type = NavType.StringType },
                    navArgument("stationName") { type = NavType.StringType; defaultValue = "Estación" }
                )
            ) { backStackEntry ->
                if (!sessionActive.value) return@composable
                val chatId = backStackEntry.arguments?.getString("chatId") ?: ""
                val usuarioArg = backStackEntry.arguments?.getString("usuario") ?: ""
                val userProfile = viewModel.userProfile.collectAsState().value
                val senderName = userProfile
                    ?.fullName
                    ?.takeIf { it.isNotBlank() }
                    ?: usuarioArg

                MessagesScreen(
                    chatId = chatId,
                    usuario = usuarioArg,
                    senderName = senderName,
                    stationName = backStackEntry.arguments?.getString("stationName") ?: "Estación",
                    lifecycle = backStackEntry.lifecycle,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }

    NavHost(navController = navController, graph = graph)

    // Un solo lugar controla las transiciones de sesión. Settings no navega
    // usando una entrada que se está retirando de la pila.
    LaunchedEffect(authenticated) {
        val currentRoute = navController.currentDestination?.route ?: return@LaunchedEffect
        val destination = when {
            authenticated && currentRoute in authRoutes -> "map"
            !authenticated && currentRoute !in authRoutes -> "login"
            else -> null
        } ?: return@LaunchedEffect
        navController.navigate(destination) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }
}
