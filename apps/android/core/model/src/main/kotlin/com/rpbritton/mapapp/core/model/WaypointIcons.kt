package com.rpbritton.mapapp.core.model

/**
 * Maps GPX waypoint `sym`/`type`/name to the waypoint icon set used by gpx.studio
 * (https://github.com/gpxstudio/gpx.studio/blob/main/website/src/lib/data/symbols.ts).
 *
 * The bundled MapLibre sprite (`map_style/sprites/mapapp*.png`) contains one rose pin per key plus
 * the generic `waypoint-pin`. Bridge and tunnel are valid gpx.studio symbol values but have no
 * glyph there, so they fall back to the generic pin.
 */
object WaypointIcons {
    /** Normalised GPX symbol/type values (and common trail-GPS aliases) -> icon key. */
    private val aliases: Map<String, String> = mapOf(
        // gpx.studio symbol values / keys
        "alert" to "alert",
        "warning" to "alert",
        "danger" to "alert",
        "anchor" to "anchor",
        "bank" to "bank",
        "beach" to "beach",
        "bike trail" to "bike_trail",
        "bike" to "bike_trail",
        "trailhead" to "bike_trail",
        "base area" to "bike_trail",
        "binoculars" to "binoculars",
        "bridge" to "bridge",
        "building" to "building",
        "campground" to "campground",
        "campgrounds" to "campground",
        "campsite" to "campground",
        "camp site" to "campground",
        "camp" to "campground",
        "car" to "car",
        "car repair" to "car_repair",
        "bike repair" to "car_repair",
        "bike shop" to "car_repair",
        "convenience store" to "convenience_store",
        "store" to "convenience_store",
        "shop" to "convenience_store",
        "crossing" to "crossing",
        "department store" to "department_store",
        "drinking water" to "drinking_water",
        "water" to "drinking_water",
        "water source" to "water_source",
        "spring" to "water_source",
        "exit" to "exit",
        "park exit" to "exit",
        "lodge" to "lodge",
        "lodging" to "lodging",
        "forest" to "forest",
        "gas station" to "gas_station",
        "gas" to "gas_station",
        "fuel" to "gas_station",
        "ground transportation" to "ground_transportation",
        "train" to "ground_transportation",
        "hotel" to "hotel",
        "house" to "house",
        "information" to "information",
        "info" to "information",
        "park" to "park",
        "parking" to "parking_area",
        "parking area" to "parking_area",
        "pharmacy" to "pharmacy",
        "picnic area" to "picnic_area",
        "picnic" to "picnic_area",
        "restaurant" to "restaurant",
        "food" to "restaurant",
        "restricted area" to "restricted_area",
        "restroom" to "restroom",
        "restrooms" to "restroom",
        "toilet" to "restroom",
        "road" to "road",
        "scenic area" to "scenic_area",
        "scenic" to "scenic_area",
        "viewpoint" to "scenic_area",
        "view" to "scenic_area",
        "shelter" to "shelter",
        "shopping center" to "shopping_center",
        "shower" to "shower",
        "summit" to "summit",
        "peak" to "summit",
        "telephone" to "telephone",
        "phone" to "telephone",
        "tunnel" to "tunnel",
    )

    /** Keys that have a dedicated icon in the bundled sprite sheet. */
    private val sprites: Set<String> = setOf(
        "alert", "anchor", "bank", "beach", "bike_trail", "binoculars", "building", "campground",
        "car", "car_repair", "convenience_store", "crossing", "department_store", "drinking_water",
        "exit", "lodge", "lodging", "forest", "gas_station", "ground_transportation", "hotel",
        "house", "information", "park", "parking_area", "pharmacy", "picnic_area", "restaurant",
        "restricted_area", "restroom", "road", "scenic_area", "shelter", "shopping_center",
        "shower", "summit", "telephone", "water_source",
    )

    /** Name fragments used only when `sym` and `type` are absent or generic. */
    private val nameHints: List<Pair<String, String>> = listOf(
        "exit" to "exit",
        "trailhead" to "bike_trail",
        "base area" to "bike_trail",
        "parking" to "parking_area",
        "water" to "drinking_water",
        "spring" to "water_source",
        "campground" to "campground",
        "campsite" to "campground",
        "shelter" to "shelter",
        "summit" to "summit",
        "peak" to "summit",
        "viewpoint" to "scenic_area",
        "scenic" to "scenic_area",
        "restroom" to "restroom",
        "toilet" to "restroom",
        "shower" to "shower",
        "bike shop" to "car_repair",
        "bike repair" to "car_repair",
        "information" to "information",
        "gas" to "gas_station",
        "picnic" to "picnic_area",
        "restaurant" to "restaurant",
    )

    fun keyFor(waypoint: GpxWaypoint): String? = keyFor(waypoint.sym, waypoint.type, waypoint.name)

    fun keyFor(sym: String?, type: String?, name: String?): String? {
        for (value in listOf(sym, type)) {
            val key = aliases[normalize(value)] ?: continue
            return key
        }
        val normalizedName = normalize(name)
        if (normalizedName.isNotEmpty()) {
            aliases[normalizedName]?.let { return it }
            for ((hint, key) in nameHints) {
                if (normalizedName.contains(hint)) return key
            }
        }
        return null
    }

    fun spriteName(key: String?): String = if (key != null && key in sprites) "wpt-$key" else "waypoint-pin"

    fun spriteFor(waypoint: GpxWaypoint): String = spriteName(keyFor(waypoint))

    private fun normalize(value: String?): String =
        value.orEmpty().trim().lowercase().replace('_', ' ').replace('-', ' ')
            .replace(Regex("\\s+"), " ")
}
