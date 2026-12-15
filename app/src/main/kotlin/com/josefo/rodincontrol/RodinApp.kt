package com.josefo.rodincontrol

import android.app.Application
import com.josefo.rodincontrol.app.AppContainer

class RodinApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
