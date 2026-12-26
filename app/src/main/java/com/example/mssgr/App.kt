package com.example.mssgr

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

class App : Application(), ViewModelStoreOwner {
    private val applicationViewModelStore = ViewModelStore()

    override val viewModelStore: ViewModelStore
        get() = applicationViewModelStore

    companion object {
        lateinit var instance: Context
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = applicationContext
    }
}