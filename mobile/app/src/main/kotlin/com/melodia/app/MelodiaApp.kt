package com.melodia.app

import android.app.Application
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.melodia.app.data.remote.firebase.FirebaseProvider
import com.melodia.app.di.AppContainer
import com.melodia.app.di.DefaultAppContainer

class MelodiaApp : Application() {

    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = true
        FirebaseProvider.firestore
        container = DefaultAppContainer(this)
    }
}
