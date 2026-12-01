package com.modelping.app

import android.app.Application

class App : Application() {
    val store by lazy { com.modelping.app.data.ProviderStore(this) }
}
