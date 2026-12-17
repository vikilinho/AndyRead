package com.andyread

import android.app.Application
import com.andyread.di.AppContainer
import com.andyread.di.DefaultAppContainer

class AndyReadApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
    }
}
