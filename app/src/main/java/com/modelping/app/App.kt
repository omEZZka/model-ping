package com.modelping.app

import android.app.Application
import com.modelping.app.data.ProbeEngine

class App : Application() {
    val engine: ProbeEngine by lazy { ProbeEngine() }
}
