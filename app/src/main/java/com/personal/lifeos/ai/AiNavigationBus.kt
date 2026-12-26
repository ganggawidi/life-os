package com.personal.lifeos.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Event bus ringan agar AI Agent dapat langsung membuka layar/modul aplikasi Life OS
 * (misal: Vault, Quantum Shield VPN, NFC Card Reader, Analitik Keuangan, Gym, Pengaturan).
 */
object AiNavigationBus {
    private val _pendingDestination = MutableStateFlow<String?>(null)
    val pendingDestination: StateFlow<String?> = _pendingDestination.asStateFlow()

    fun navigateTo(destination: String) {
        _pendingDestination.value = destination.trim().uppercase()
    }

    fun consume() {
        _pendingDestination.value = null
    }
}
