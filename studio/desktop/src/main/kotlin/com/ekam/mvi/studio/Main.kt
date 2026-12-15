package com.ekam.mvi.studio

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong
fun main() = application {
  Window(
    onCloseRequest = ::exitApplication,
    title = "Ekam Studio",
  ) {
    MaterialTheme(colorScheme = studioColorScheme()) {
      StudioApp()
    }
  }
}

internal enum class StudioPanel(val label: String) {
  Timeline("Event timeline"),
  Commands("Command monitor"),
  State("State inspector"),
}

@Composable
private fun StudioApp() {
  val session = remember { StudioSession() }
  DisposableEffect(session) {
    onDispose { session.disconnect() }
  }
  StudioWorkspace(session)
}
