package com.modelping.app.widget

import android.content.Intent
import android.widget.RemoteViewsService

class WidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent) = WidgetFactory(applicationContext)
}
