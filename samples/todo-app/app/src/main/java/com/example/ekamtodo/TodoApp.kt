package com.example.ekamtodo

import android.app.Application
import com.ekam.mvi.core.EkamRuntimeConfig
import com.ekam.mvi.platform.EkamPlatform

class TodoApp : Application() {
  lateinit var ekamPlatform: EkamPlatform
    private set

  override fun onCreate() {
    super.onCreate()
    EkamRuntimeConfig.configure(isDebug = BuildConfig.DEBUG)
    ekamPlatform = EkamPlatform.build(applicationContext) {
      // Uses all 15 built-in defaults (DataStore, WorkManager, OkHttp, etc.)
    }
  }
}
