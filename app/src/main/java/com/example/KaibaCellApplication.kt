package com.example

import android.app.Application
import com.example.service.KaibaCellEngine

class KaibaCellApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    // Initialize the process-scoped Kaiba Cell engine so signaling, notifications,
    // and keep-alive work seamlessly even when MainActivity is closed.
    KaibaCellEngine.getInstance(this)
  }
}
