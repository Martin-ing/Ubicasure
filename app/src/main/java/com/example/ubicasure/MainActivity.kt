package com.example.ubicasure

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.example.ubicasure.ui.theme.UbicasureTheme
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
                val sessionReady by usuarioViewModel.sessionReady.collectAsState()

                LaunchedEffect(usuarioViewModel) {
                    usuarioViewModel.setContext(applicationContext)
                }

                Surface(color = MaterialTheme.colorScheme.background) {
                    if (sessionReady) {
                        val navController = rememberNavController()
                        AppNavigation(
                            navController = navController,
                            usuario = usuario,
                            viewModel = usuarioViewModel,
                            signOut = usuarioViewModel::signOut
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
}
