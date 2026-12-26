package com.rpbritton.mapapp

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.rpbritton.mapapp.core.data.gpx.GpxFileReader
import com.rpbritton.mapapp.core.designsystem.theme.MapAppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as MapAppApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleOpenIntent(intent)
        setContent {
            MapAppTheme {
                MapApp(container)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenIntent(intent)
    }

    /** "Open with" / Share from Drive, Files, email, etc. imports the GPX and opens it on the map. */
    private fun handleOpenIntent(intent: Intent?) {
        val uri = GpxOpen.uriFrom(intent) ?: return
        val mimeType = intent?.type
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = GpxFileReader.read(this@MainActivity, uri, mimeType) ?: return@runCatching null
                    container.routeRepository.importLocalFile(file.first, file.second)
                }.getOrNull()
            }
            if (result != null) {
                container.mapFocus.value = result.id
                container.pendingRouteOpen.value = result.id
            } else {
                Toast.makeText(this@MainActivity, "Could not open that file as GPX", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
