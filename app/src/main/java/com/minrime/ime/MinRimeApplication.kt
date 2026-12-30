package com.minrime.ime

import android.app.Application
import com.minrime.ime.data.AppContainer

class MinRimeApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        instance = this
    }

    companion object {
        @Volatile
        lateinit var instance: MinRimeApplication
            private set
    }
}
