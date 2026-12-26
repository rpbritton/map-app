package com.rpbritton.mapapp

import android.app.Application
import androidx.work.Configuration
import com.rpbritton.mapapp.core.data.DataGraph
import org.maplibre.android.MapLibre

class MapAppApplication : Application(), Configuration.Provider {
    lateinit var container: DataGraph
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(container.workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        container = DataGraph(this)
        container.init()
    }
}
