package com.rpbritton.mapapp.feature.map

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Anchor
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.CarRental
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Construction
import androidx.compose.material.icons.rounded.Cottage
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DoorSliding
import androidx.compose.material.icons.rounded.Festival
import androidx.compose.material.icons.rounded.Forest
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.LocalDrink
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.ui.graphics.vector.ImageVector
import com.rpbritton.mapapp.core.model.GpxWaypoint
import com.rpbritton.mapapp.core.model.WaypointIcons

/** Material icon matching the gpx.studio waypoint symbol shown on the map pin. */
internal fun waypointIcon(
    waypoint: GpxWaypoint,
    overrides: Map<String, String> = emptyMap(),
): ImageVector {
    val key = WaypointIcons.keyFor(waypoint)
    val override = key?.let { overrides[it] } ?: overrides["*"]
    return iconByName(override ?: key)
}

private fun iconByName(name: String?): ImageVector = when (name) {
    "alert" -> Icons.Rounded.Warning
    "anchor" -> Icons.Rounded.Anchor
    "bank" -> Icons.Rounded.AccountBalance
    "beach" -> Icons.Rounded.BeachAccess
    "bike_trail" -> Icons.Rounded.DirectionsBike
    "binoculars" -> Icons.Rounded.Visibility
    "building" -> Icons.Rounded.Business
    "campground", "shelter" -> Icons.Rounded.Festival
    "car" -> Icons.Rounded.CarRental
    "car_repair" -> Icons.Rounded.Build
    "convenience_store", "department_store", "shopping_center" -> Icons.Rounded.Storefront
    "crossing" -> Icons.Rounded.Close
    "drinking_water", "water_source" -> Icons.Rounded.LocalDrink
    "exit" -> Icons.Rounded.Logout
    "lodge", "house" -> Icons.Rounded.Cottage
    "lodging", "hotel" -> Icons.Rounded.Hotel
    "forest" -> Icons.Rounded.Forest
    "gas_station" -> Icons.Rounded.LocalGasStation
    "ground_transportation" -> Icons.Rounded.Train
    "information" -> Icons.Rounded.Info
    "park" -> Icons.Rounded.Park
    "parking_area" -> Icons.Rounded.LocalParking
    "pharmacy" -> Icons.Rounded.LocalPharmacy
    "picnic_area", "restaurant" -> Icons.Rounded.Restaurant
    "restricted_area" -> Icons.Rounded.Construction
    "restroom" -> Icons.Rounded.Wc
    "road" -> Icons.Rounded.Route
    "scenic_area" -> Icons.Rounded.Landscape
    "shower" -> Icons.Rounded.Shower
    "summit" -> Icons.Rounded.Terrain
    "telephone" -> Icons.Rounded.Phone
    "tunnel" -> Icons.Rounded.DoorSliding
    else -> Icons.Rounded.Place
}
