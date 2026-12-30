package com.minrime.ime

import android.app.Application

class MinRimeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        @Volatile
        lateinit var instance: MinRimeApplication
            private set
    }
}
