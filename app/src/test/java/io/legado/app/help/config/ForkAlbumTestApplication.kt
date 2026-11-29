package io.legado.app.help.config

import android.app.Application
import splitties.init.injectAsAppCtx

class ForkAlbumTestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        injectAsAppCtx()
    }
}
