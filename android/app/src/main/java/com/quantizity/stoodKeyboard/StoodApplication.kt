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
}
