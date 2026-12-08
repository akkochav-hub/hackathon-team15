package il.isight.nav.route

import il.isight.nav.guide.LatLng
import il.isight.nav.guide.Polyline
import il.isight.nav.guide.RawStep
import il.isight.nav.guide.Step
import il.isight.nav.guide.Steps
import il.isight.nav.guide.Stop
import il.isight.nav.guide.TransitInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * Asks Google's Routes API for a walking or bus route.
 * Blocking: call it from a background thread.
 *
 * The key is restricted to this Android app in Google Cloud, so every request says which app
 * it comes from (package name + SHA-1 of the signing certificate).
 */
class RoutesClient(
    private val apiKey: String,
    private val packageName: String,
    private val certSha1: String?,
) {
    enum class Mode { WALK, TRANSIT }

    sealed class Destination {
        /** What the user said, e.g. "שמאי 10 ירושלים": Google finds the place. */
        data class Address(val text: String) : Destination()
        data class Point(val at: LatLng) : Destination()
    }

    data class Route(
        val steps: List<Step>,
        val distanceMeters: Double,
        /** Already in Hebrew, e.g. "12 דקות". */
        val durationText: String?,
        val end: LatLng,
    )

    sealed class Result {
        data class Found(val route: Route) : Result()
        object NotFound : Result()
        data class KeyProblem(val message: String) : Result()
        data class Failed(val message: String) : Result()
    }

    companion object {
        private const val ENDPOINT = "https://routes.googleapis.com/directions/v2:computeRoutes"
        private const val FIELD_MASK = "routes.distanceMeters,routes.localizedValues," +
            "routes.legs.steps.distanceMeters,routes.legs.steps.polyline," +
            "routes.legs.steps.startLocation,routes.legs.steps.endLocation," +
            "routes.legs.steps.navigationInstruction,routes.legs.steps.travelMode," +
            "routes.legs.steps.transitDetails"
    }

    fun compute(origin: LatLng, destination: Destination, mode: Mode): Result {
        val body = JSONObject()
            .put("origin", waypoint(origin))
            .put(
                "destination",
                when (destination) {
                    is Destination.Address -> JSONObject().put("address", destination.text)
                    is Destination.Point -> waypoint(destination.at)
                },
            )
            .put("travelMode", mode.name)
            .put("languageCode", "he")
            .put("regionCode", "IL")
            .put("units", "METRIC")
        if (mode == Mode.TRANSIT) {
            body.put("departureTime", Instant.now().toString())
            body.put(
                "transitPreferences",
                JSONObject()
                    .put("allowedTravelModes", JSONArray().put("BUS"))
                    .put("routingPreference", "LESS_WALKING"), // less walking matters more than speed here
            )
        }

        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("X-Goog-Api-Key", apiKey)
            conn.setRequestProperty("X-Goog-FieldMask", FIELD_MASK)
            conn.setRequestProperty("X-Android-Package", packageName)
            if (certSha1 != null) conn.setRequestProperty("X-Android-Cert", certSha1)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            when {
                code == 200 -> parse(text)?.let { Result.Found(it) } ?: Result.NotFound
                isKeyProblem(code, text) -> Result.KeyProblem(errorMessage(text))
                (code == 400 || code == 404) && destination is Destination.Address -> Result.NotFound
                else -> Result.Failed("HTTP $code ${errorMessage(text)}")
            }
        } catch (e: IOException) {
            Result.Failed(e.toString())
        } catch (e: org.json.JSONException) {
            Result.Failed(e.toString())
        } finally {
            conn.disconnect()
        }
    }

    private fun waypoint(p: LatLng) = JSONObject().put(
        "location",
        JSONObject().put("latLng", JSONObject().put("latitude", p.lat).put("longitude", p.lng)),
    )

    private fun isKeyProblem(code: Int, text: String) =
        code == 401 || code == 403 || text.contains("API key", ignoreCase = true)

    private fun errorMessage(text: String): String = try {
        JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
    } catch (e: org.json.JSONException) {
        text.take(200)
    }

    private fun JSONObject.str(name: String): String? = optString(name, "").takeIf { it.isNotBlank() && it != "null" }

    private fun latLng(location: JSONObject?): LatLng? {
        val ll = location?.optJSONObject("latLng") ?: return null
        if (!ll.has("latitude") || !ll.has("longitude")) return null
        return LatLng(ll.getDouble("latitude"), ll.getDouble("longitude"))
    }

    /** Google's answer → steps for the guide. null when there is no route. */
    private fun parse(text: String): Route? {
        val routes = JSONObject(text).optJSONArray("routes") ?: return null
        if (routes.length() == 0) return null
        val route = routes.getJSONObject(0)

        val raw = ArrayList<RawStep>()
        val legs = route.optJSONArray("legs") ?: JSONArray()
        for (l in 0 until legs.length()) {
            val steps = legs.getJSONObject(l).optJSONArray("steps") ?: continue
            for (k in 0 until steps.length()) {
                val s = steps.getJSONObject(k)
                var path = s.optJSONObject("polyline")?.str("encodedPolyline")?.let { Polyline.decode(it) } ?: emptyList()
                if (path.size < 2) {
                    val a = latLng(s.optJSONObject("startLocation"))
                    val b = latLng(s.optJSONObject("endLocation"))
                    if (a != null && b != null) path = listOf(a, b)
                }
                val maneuver = s.optJSONObject("navigationInstruction")?.str("maneuver")
                raw.add(RawStep(path, maneuver, s.optJSONObject("transitDetails")?.let { transit(it, path) }))
            }
        }
        val steps = Steps.normalize(raw)
        if (steps.isEmpty()) return null
        return Route(
            steps = steps,
            distanceMeters = route.optDouble("distanceMeters", 0.0),
            durationText = route.optJSONObject("localizedValues")?.optJSONObject("duration")?.str("text"),
            end = steps.last().path.last(),
        )
    }

    private fun transit(t: JSONObject, path: List<LatLng>): TransitInfo? {
        if (path.size < 2) return null
        val stops = t.optJSONObject("stopDetails")
        val from = stops?.optJSONObject("departureStop")
        val to = stops?.optJSONObject("arrivalStop")
        val line = t.optJSONObject("transitLine")
        return TransitInfo(
            line = line?.str("nameShort") ?: line?.str("name") ?: "",
            vehicle = line?.optJSONObject("vehicle")?.optJSONObject("name")?.str("text") ?: "אוטובוס",
            headsign = t.str("headsign") ?: "",
            departureTime = t.optJSONObject("localizedValues")?.optJSONObject("departureTime")
                ?.optJSONObject("time")?.str("text"),
            from = Stop(from?.str("name") ?: "", latLng(from?.optJSONObject("location")) ?: path.first()),
            to = Stop(to?.str("name") ?: "", latLng(to?.optJSONObject("location")) ?: path.last()),
        )
    }
}
