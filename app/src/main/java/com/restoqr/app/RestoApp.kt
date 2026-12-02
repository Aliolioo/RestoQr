package com.restoqr.app

import android.app.Application
import com.restoqr.app.data.AppContainer

class RestoApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer()
    }
}
