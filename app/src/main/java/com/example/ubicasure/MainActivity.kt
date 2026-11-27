package com.example.ubicasure

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.ubicasure.ui.theme.UbicasureTheme
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.navigation.compose.rememberNavController
import com.example.ubicasure.navigation.AppNavigation
import com.example.ubicasure.screens.Login.LoginViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            UbicasureTheme {
                val usuarioViewModel: LoginViewModel = viewModel()
                val usuario by usuarioViewModel.usuario.collectAsState()
                val navController = rememberNavController()

                Surface(color = MaterialTheme.colorScheme.background) {
                    AppNavigation(
                        navController = navController,
                        usuario = usuario,
                        viewModel = usuarioViewModel,
                        signOut = usuarioViewModel::signOut
                    )
                }
            }
        }
    }
}
