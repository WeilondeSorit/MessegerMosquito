package com.example.mssgr

import android.app.Application
import android.content.Context

class App : Application() {
    companion object {
        lateinit var instance: Context
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = applicationContext
    }
}