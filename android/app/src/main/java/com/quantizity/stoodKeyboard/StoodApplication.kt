package com.quantizity.stoodKeyboard

import android.app.Application
import com.quantizity.stoodKeyboard.di.AppContainer
import com.quantizity.stoodKeyboard.di.DefaultAppContainer

class StoodApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            container.ttsEngineMemoryManager.onTrimMemory(level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::container.isInitialized) {
            container.ttsEngineMemoryManager.onLowMemory()
        }
    }
}
