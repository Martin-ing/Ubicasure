package com.example.ubicasure.api

import com.example.ubicasure.auth.FirebaseTokenProvider
import com.example.ubicasure.models.UserProfile
import com.google.firebase.auth.FirebaseAuth
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class UserProfileRepository {
    private val api = Retrofit.Builder()
        .baseUrl("https://ubicasure-back-402661808663.us-central1.run.app/")
        .addConverterFactory(GsonConverterFactory.create())
        .build().create(UserApiService::class.java)

    suspend fun currentProfile(): UserProfile {
        val auth = FirebaseAuth.getInstance()
        val user = auth.currentUser ?: error("Inicia sesión para continuar.")
        val email = user.email?.takeIf { it.isNotBlank() } ?: error("No se pudo identificar tu sesión.")
        val profile = api.getUserByEmail(email, FirebaseTokenProvider.getAuthorizationHeader())
        check(auth.currentUser?.uid == user.uid && profile.email.equals(email, ignoreCase = true)) {
            "La sesión cambió durante la consulta."
        }
        return profile
    }
}
