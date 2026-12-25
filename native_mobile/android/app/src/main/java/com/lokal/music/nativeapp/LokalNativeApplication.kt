package com.lokal.music.nativeapp

import android.app.Application
import com.lokal.music.nativeapp.core.FlutterMigration
import com.lokal.music.nativeapp.core.LokalCoreClient
import com.lokal.music.nativeapp.core.LokalDiagnostics
import com.lokal.music.nativeapp.morneye.MorneyePackages
import java.io.File

class LokalNativeApplication : Application() {
    lateinit var core: LokalCoreClient
        private set

    val morneye: MorneyePackages by lazy { MorneyePackages(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        LokalDiagnostics.install(this)
        core = LokalCoreClient()
        val dbFile = File(filesDir, "lokal_native.db")
        try {
            core.init(dbFile.absolutePath)
            LokalDiagnostics.info("Core", "Rust core initialized at ${dbFile.name}")
            FlutterMigration.runIfNeeded(applicationContext, core)
        } catch (t: Throwable) {
            LokalDiagnostics.error("Core", "Rust core init failed", t)
            throw t
        }
    }
}
