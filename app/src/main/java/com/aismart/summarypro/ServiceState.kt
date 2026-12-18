package com.aismart.summarypro

import kotlinx.coroutines.flow.MutableStateFlow

object ServiceState {
    val listenerConnected = MutableStateFlow(false)
}
