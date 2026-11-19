package com.example.ubicasure.viewModels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ubicasure.auth.FirebaseTokenProvider
import com.example.ubicasure.tracking.TrackingRepository
import com.example.ubicasure.tracking.TrackingViewer
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

class TrackingViewModel : ViewModel() {
    private val auth = FirebaseAuth.getInstance()
    private var ownerUid = auth.currentUser?.uid
    private val viewer = TrackingViewer(viewModelScope, TrackingRepository(), FirebaseTokenProvider::getAuthorizationHeader)
    val state = viewer.state
    private val authListener = FirebaseAuth.AuthStateListener { firebase ->
        if (firebase.currentUser?.uid != ownerUid) {
            ownerUid = firebase.currentUser?.uid
            val signedIn = ownerUid != null
            viewModelScope.launch { viewer.resetSession(restart = signedIn) }
        }
    }

    init { auth.addAuthStateListener(authListener) }

    fun showMap(stationsLoaded: Boolean) = viewer.show(stationsLoaded)
    fun allowLookup() = viewer.allowLookup()
    fun hideMap() = viewer.hide()
    fun refresh() = viewer.refresh(forceToken = true)
    fun watch(trackingId: String) = viewer.watch(trackingId)
    fun stopWatching() = viewer.stopWatching()

    override fun onCleared() {
        auth.removeAuthStateListener(authListener)
        viewer.close()
        super.onCleared()
    }
}
