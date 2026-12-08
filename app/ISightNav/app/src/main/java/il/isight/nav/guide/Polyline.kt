package il.isight.nav.guide

/** Decodes Google's "encoded polyline" format (the path of each step in the Routes API answer). */
object Polyline {
    fun decode(encoded: String): List<LatLng> {
        val points = ArrayList<LatLng>()
        var index = 0
        var lat = 0
        var lng = 0
        while (index < encoded.length) {
            for (axis in 0..1) {
                var result = 0
                var shift = 0
                var b: Int
                do {
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1f) shl shift)
                    shift += 5
                } while (b >= 0x20)
                val delta = if (result and 1 != 0) (result shr 1).inv() else result shr 1
                if (axis == 0) lat += delta else lng += delta
            }
            points.add(LatLng(lat / 1e5, lng / 1e5))
        }
        return points
    }
}
