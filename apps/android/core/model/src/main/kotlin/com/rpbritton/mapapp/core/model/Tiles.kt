package com.rpbritton.mapapp.core.model

/** Tile wire formats we serve from the local tile server. */
enum class TileFormat(val mimeType: String) {
    MVT("application/x-protobuf"),
    PNG("image/png"),
    JPEG("image/jpeg"),
}

/** Identifies one tile of one source. [source] is one of [TileCatalog] constants. */
data class TileKey(val source: String, val coord: TileCoord) {
    val x: Int get() = coord.x
    val y: Int get() = coord.y
    val z: Int get() = coord.z
}

/** A tile as stored/served; [gzip] means the bytes are gzip-compressed on the wire. */
data class TileData(
    val bytes: ByteArray,
    val format: TileFormat,
    val gzip: Boolean = false,
) {
    override fun equals(other: Any?): Boolean =
        other is TileData && format == other.format && gzip == other.gzip && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = 31 * (31 * bytes.contentHashCode() + format.hashCode()) + gzip.hashCode()

    companion object {
        fun isGzip(bytes: ByteArray): Boolean =
            bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()
    }
}

/** Outcome of asking an upstream source for a tile. */
sealed interface TileFetch {
    data class Data(val tile: TileData) : TileFetch
    data object NotFound : TileFetch
    data class AuthRequired(val detail: String) : TileFetch
    data class Failure(val message: String) : TileFetch
}

/** Storage statistics for the tile cache UI. */
data class TileStoreStats(
    val totalTiles: Int,
    val totalBytes: Long,
    val pinnedTiles: Int,
    val pinnedBytes: Long,
) {
    val unpinnedTiles: Int get() = totalTiles - pinnedTiles
}
