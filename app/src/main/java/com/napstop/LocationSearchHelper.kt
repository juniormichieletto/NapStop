package com.napstop

import android.content.Context
import android.location.Geocoder
import com.napstop.util.DestinationCategory
import com.napstop.util.DestinationDisplayFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SearchResult(
    val title: String,
    val subtitle: String,
    val geoPoint: GeoPoint,
    val category: DestinationCategory = DestinationCategory.POI,
    val name: String = title
) {
    // Secondary constructor for compatibility
    constructor(name: String, geoPoint: GeoPoint) : this(
        title = name,
        subtitle = "",
        geoPoint = geoPoint,
        category = DestinationCategory.POI,
        name = name
    )
}

object LocationSearchHelper {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun searchLocation(
        context: Context,
        query: String,
        currentLocation: GeoPoint? = null
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val results = mutableListOf<ScoredResult>()

        // 1. OpenStreetMap Nominatim API with rich addressdetails, extratags, and soft proximity bias
        try {
            val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
            val urlBuilder = StringBuilder("https://nominatim.openstreetmap.org/search?q=$encodedQuery&format=json&addressdetails=1&extratags=1&namedetails=1&limit=15")

            // Soft-bias proximity via viewbox with bounded=0 (does NOT exclude distant results)
            if (currentLocation != null) {
                val minLon = currentLocation.longitude - 0.75
                val maxLon = currentLocation.longitude + 0.75
                val minLat = currentLocation.latitude - 0.75
                val maxLat = currentLocation.latitude + 0.75
                urlBuilder.append("&viewbox=$minLon,$maxLat,$maxLon,$minLat&bounded=0")
            }

            val request = Request.Builder()
                .url(urlBuilder.toString())
                .header("User-Agent", "CommuteWakeApp/1.0 (${context.packageName})")
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bodyString = response.body?.string()
                    if (!bodyString.isNullOrEmpty()) {
                        val jsonArray = JSONArray(bodyString)
                        for (i in 0 until jsonArray.length()) {
                            val obj = jsonArray.getJSONObject(i)
                            val lat = obj.optDouble("lat", 0.0)
                            val lon = obj.optDouble("lon", 0.0)
                            val geoPoint = GeoPoint(lat, lon)

                            val rawName = obj.optString("name", "")
                            val className = obj.optString("class", "")
                            val typeName = obj.optString("type", "")
                            val displayName = obj.optString("display_name", "")
                            val importance = obj.optDouble("importance", 0.3)

                            val extraTags = jsonObjectToMap(obj.optJSONObject("extratags"))
                            val address = jsonObjectToMap(obj.optJSONObject("address"))

                            val formatted = DestinationDisplayFormatter.format(
                                rawName = rawName,
                                className = className,
                                typeName = typeName,
                                extraTags = extraTags,
                                address = address,
                                displayName = displayName
                            )

                            val searchResult = SearchResult(
                                title = formatted.primaryTitle,
                                subtitle = formatted.secondarySubtitle,
                                geoPoint = geoPoint,
                                category = formatted.category,
                                name = formatted.primaryTitle
                            )

                            val score = computeRelevanceScore(
                                query = cleanQuery,
                                result = searchResult,
                                providerImportance = importance,
                                currentLocation = currentLocation
                            )

                            results.add(ScoredResult(searchResult, score))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 2. If Nominatim returns few results or fails, fall back to Android Geocoder
        if (results.size < 2 && Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context, Locale.getDefault())
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocationName(cleanQuery, 5)
                if (!addresses.isNullOrEmpty()) {
                    for (address in addresses) {
                        val primary = address.featureName ?: address.thoroughfare ?: address.locality ?: cleanQuery
                        val secondary = buildString {
                            if (!address.locality.isNullOrBlank() && address.locality != primary) {
                                append(address.locality)
                            }
                            if (!address.postalCode.isNullOrBlank()) {
                                if (isNotEmpty()) append(" ")
                                append(address.postalCode.split(" ").firstOrNull() ?: address.postalCode)
                            }
                        }.ifBlank { address.countryName.orEmpty() }

                        val pt = GeoPoint(address.latitude, address.longitude)
                        val searchResult = SearchResult(
                            title = primary,
                            subtitle = secondary,
                            geoPoint = pt,
                            category = DestinationCategory.POI,
                            name = primary
                        )
                        val score = computeRelevanceScore(cleanQuery, searchResult, 0.4, currentLocation)
                        results.add(ScoredResult(searchResult, score))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // Sort descending by calculated score and deduplicate by title + subtitle
        results.distinctBy { "${it.result.title}|${it.result.subtitle}" }
            .sortedByDescending { it.score }
            .map { it.result }
    }

    private data class ScoredResult(
        val result: SearchResult,
        val score: Double
    )

    private fun computeRelevanceScore(
        query: String,
        result: SearchResult,
        providerImportance: Double,
        currentLocation: GeoPoint?
    ): Double {
        val qLower = query.lowercase(Locale.ROOT)
        val titleLower = result.title.lowercase(Locale.ROOT)

        // 1. Textual relevance (0.0 to 1.0)
        val textScore = when {
            titleLower == qLower -> 1.0
            titleLower.startsWith(qLower) -> 0.85
            titleLower.contains(qLower) -> 0.70
            result.subtitle.lowercase(Locale.ROOT).contains(qLower) -> 0.55
            else -> 0.35
        }

        // 2. Transit priority bonus (Underground, Elizabeth Line, DLR, Train, Bus, Tram)
        val transitBonus = when (result.category) {
            DestinationCategory.UNDERGROUND,
            DestinationCategory.ELIZABETH_LINE,
            DestinationCategory.DLR -> 0.18
            DestinationCategory.TRAIN_STATION -> 0.15
            DestinationCategory.BUS_STOP,
            DestinationCategory.TRAM_STOP -> 0.10
            else -> 0.0
        }

        // 3. Proximity soft-bias bonus (never penalizes distant matches)
        var proximityBonus = 0.0
        if (currentLocation != null) {
            val distKm = distanceBetweenKm(
                currentLocation.latitude, currentLocation.longitude,
                result.geoPoint.latitude, result.geoPoint.longitude
            )
            proximityBonus = when {
                distKm < 10.0 -> 0.12
                distKm < 35.0 -> 0.08
                distKm < 80.0 -> 0.04
                else -> 0.0
            }
        }

        return (textScore * 0.50) + (providerImportance * 0.20) + transitBonus + proximityBonus
    }

    private fun distanceBetweenKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadius = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadius * c
    }

    private fun jsonObjectToMap(jsonObj: JSONObject?): Map<String, String> {
        if (jsonObj == null) return emptyMap()
        val map = mutableMapOf<String, String>()
        val keys = jsonObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = jsonObj.optString(key, "")
        }
        return map
    }
}
