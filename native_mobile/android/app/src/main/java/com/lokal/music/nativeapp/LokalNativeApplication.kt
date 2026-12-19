package com.lokal.music.nativeapp

import android.app.Application
import com.lokal.music.nativeapp.core.LokalCoreClient
import com.lokal.music.nativeapp.morneye.MorneyePackages
import java.io.File

class LokalNativeApplication : Application() {
    lateinit var core: LokalCoreClient
        private set

    val morneye: MorneyePackages by lazy { MorneyePackages(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        core = LokalCoreClient()
        val dbFile = File(filesDir, "lokal_native.db")
        core.init(dbFile.absolutePath)
    }
}
