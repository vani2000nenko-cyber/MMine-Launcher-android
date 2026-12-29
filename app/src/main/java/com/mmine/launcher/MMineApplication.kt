package com.mmine.launcher

import android.app.Application

/**
 * Application entry point for MMine Mobile.
 * Storage is strictly scoped to [getExternalFilesDir] so Scoped Storage
 * on Android 11–16 never requires broad storage permissions.
 */
class MMineApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        @Volatile
        lateinit var instance: MMineApplication
            private set
    }
}
