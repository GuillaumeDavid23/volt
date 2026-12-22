package fr.hexoria.volt.ev.traffic

data class GeoPoint(val lat: Double, val lon: Double) {
    init {
        require(lat in -90.0..90.0 && lon in -180.0..180.0) { "Invalid coordinates: $lat, $lon" }
    }
}
