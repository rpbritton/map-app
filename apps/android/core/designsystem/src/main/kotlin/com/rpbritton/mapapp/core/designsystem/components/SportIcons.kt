package com.rpbritton.mapapp.core.designsystem.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.PedalBike
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Maps the icon hint from a sport profile manifest entry to a Material icon. Unknown hints fall
 * back to a generic route icon, so new profiles never need UI changes to appear.
 */
object SportIcons {
    fun icon(key: String): ImageVector = when (key) {
        "bike", "mtb" -> Icons.Rounded.DirectionsBike
        "hike", "hiking", "walk" -> Icons.Rounded.Hiking
        "gravel", "road" -> Icons.Rounded.PedalBike
        "run", "running" -> Icons.Rounded.DirectionsRun
        "terrain", "trail" -> Icons.Rounded.Terrain
        "explore", "outdoor" -> Icons.Rounded.Explore
        else -> Icons.Rounded.Route
    }
}
