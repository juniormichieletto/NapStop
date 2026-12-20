package com.napstop

import android.content.Context
import android.location.Geocoder
import com.napstop.util.DestinationCategory
import com.napstop.util.DestinationDisplayFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    val name: String = title,
    val distanceMeters: Float? = null,
    val isSavedStop: Boolean = false,
    val isRecentStop: Boolean = false,
    val savedRadiusMeters: Float? = null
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

internal data class RemoteSearchCandidate(
    val result: SearchResult,
    val providerImportance: Double,
    val isLocalSource: Boolean
)

object LocationSearchHelper {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    /**
     * Instantly filters local saved stops & previously alarmed/recent stops matching [query].
     * Saved stops are always prioritized first, followed by previously used stops,
     * sorted by match quality and closest distance when [currentLocation] is available.
     */
    fun buildLocalMatches(
        query: String,
        savedAlarms: List<SavedAlarm>,
        recentSearches: List<RecentSearch> = emptyList(),
        currentLocation: GeoPoint? = null
    ): List<SearchResult> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        val normQuery = normalizeForMatch(cleanQuery)
        val queryTokens = normQuery.split(" ").filter { it.isNotBlank() }
        if (queryTokens.isEmpty()) return emptyList()

        val savedMatches = savedAlarms
            .mapNotNull { alarm ->
                val matchRank = computeLocalMatchRank(normQuery, queryTokens, alarm.name, "")
                if (matchRank <= 0) return@mapNotNull null

                val point = GeoPoint(alarm.latitude, alarm.longitude)
                val distMeters = currentLocation?.let {
                    distanceBetweenMeters(it.latitude, it.longitude, point.latitude, point.longitude)
                }
                val category = StopCategory.fromName(alarm.category)
                val result = SearchResult(
                    title = alarm.name,
                    subtitle = "${category.label} · Saved stop",
                    geoPoint = point,
                    category = if (category == StopCategory.TRANSIT) {
                        DestinationCategory.TRAIN_STATION
                    } else {
                        DestinationCategory.POI
                    },
                    name = alarm.name,
                    distanceMeters = distMeters,
                    isSavedStop = true,
                    savedRadiusMeters = alarm.radius
                )
                Triple(result, matchRank, distMeters ?: Float.MAX_VALUE)
            }
            .sortedWith(
                compareByDescending<Triple<SearchResult, Int, Float>> { it.second }
                    .thenBy { it.third }
            )
            .map { it.first }

        val recentMatches = recentSearches
            .mapNotNull { recent ->
                val lat = recent.latitude ?: return@mapNotNull null
                val lon = recent.longitude ?: return@mapNotNull null
                val matchRank = computeLocalMatchRank(normQuery, queryTokens, recent.title, recent.subtitle)
                if (matchRank <= 0) return@mapNotNull null

                val point = GeoPoint(lat, lon)
                val distMeters = currentLocation?.let {
                    distanceBetweenMeters(it.latitude, it.longitude, point.latitude, point.longitude)
                }
                val result = SearchResult(
                    title = recent.title,
                    subtitle = recent.subtitle.ifBlank { "Previously used stop" },
                    geoPoint = point,
                    category = DestinationCategory.POI,
                    name = recent.title,
                    distanceMeters = distMeters,
                    isRecentStop = true
                )
                Triple(result, matchRank, distMeters ?: Float.MAX_VALUE)
            }
            .sortedWith(
                compareByDescending<Triple<SearchResult, Int, Float>> { it.second }
                    .thenBy { it.third }
            )
            .map { it.first }

        val combined = mutableListOf<SearchResult>()
        savedMatches.forEach { combined.add(it) }
        recentMatches.forEach { recent ->
            if (!isNearDuplicate(recent, combined)) {
                combined.add(recent)
            }
        }
        return combined
    }

    suspend fun searchLocation(
        context: Context,
        query: String,
        currentLocation: GeoPoint? = null,
        savedAlarms: List<SavedAlarm> = emptyList(),
        recentSearches: List<RecentSearch> = emptyList()
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val remoteCandidates = mutableListOf<RemoteSearchCandidate>()

        coroutineScope {
            // 1. Photon by Komoot (fast OSM proximity-biased POI & partial brand autocomplete)
            val photonDeferred = async {
                fetchPhotonResults(context, cleanQuery, currentLocation)
            }

            // 2. Tight local bounded Nominatim query (~10 km radius) when GPS fix is available
            val localNominatimDeferred = async {
                if (currentLocation != null) {
                    fetchNominatimResults(
                        context = context,
                        query = cleanQuery,
                        currentLocation = currentLocation,
                        boxDeltaDeg = 0.09,
                        bounded = true,
                        limit = 12
                    )
                } else {
                    emptyList()
                }
            }

            val photonResults = photonDeferred.await()
            val localNominatimResults = localNominatimDeferred.await()
            remoteCandidates.addAll(photonResults)
            remoteCandidates.addAll(localNominatimResults)
        }

        // 3. Broader Nominatim query if no GPS fix OR local results are sparse (e.g., distant city/station)
        if (currentLocation == null || remoteCandidates.size < 5) {
            val broadNominatim = fetchNominatimResults(
                context = context,
                query = cleanQuery,
                currentLocation = currentLocation,
                boxDeltaDeg = 0.75,
                bounded = false,
                limit = 12
            )
            remoteCandidates.addAll(broadNominatim)
        }

        // 4. Android Geocoder fallback if network providers return very few results
        if (remoteCandidates.size < 2 && Geocoder.isPresent()) {
            remoteCandidates.addAll(fetchGeocoderResults(context, cleanQuery, currentLocation))
        }

        rankAndMergeResults(
            query = cleanQuery,
            savedAlarms = savedAlarms,
            recentSearches = recentSearches,
            remoteCandidates = remoteCandidates,
            currentLocation = currentLocation
        )
    }

    internal fun rankAndMergeResults(
        query: String,
        savedAlarms: List<SavedAlarm>,
        recentSearches: List<RecentSearch>,
        remoteCandidates: List<RemoteSearchCandidate>,
        currentLocation: GeoPoint?,
        maxResults: Int = 15
    ): List<SearchResult> {
        val localResults = buildLocalMatches(
            query = query,
            savedAlarms = savedAlarms,
            recentSearches = recentSearches,
            currentLocation = currentLocation
        )

        val scoredRemote = remoteCandidates.map { candidate ->
            val distMeters = currentLocation?.let {
                distanceBetweenMeters(
                    it.latitude,
                    it.longitude,
                    candidate.result.geoPoint.latitude,
                    candidate.result.geoPoint.longitude
                )
            }
            val enriched = candidate.result.copy(distanceMeters = distMeters)
            val score = computeRemoteRelevanceScore(
                query = query,
                result = enriched,
                providerImportance = candidate.providerImportance,
                distanceMeters = distMeters
            )
            ScoredResult(enriched, score)
        }.sortedWith(
            compareByDescending<ScoredResult> { it.score }
                .thenBy { it.result.distanceMeters ?: Float.MAX_VALUE }
        )

        val merged = mutableListOf<SearchResult>()
        localResults.forEach { local ->
            if (!isNearDuplicate(local, merged)) {
                merged.add(local)
            }
        }
        for (scored in scoredRemote) {
            if (merged.size >= maxResults) break
            if (!isNearDuplicate(scored.result, merged)) {
                merged.add(scored.result)
            }
        }
        return merged.take(maxResults)
    }

    private fun fetchPhotonResults(
        context: Context,
        query: String,
        currentLocation: GeoPoint?
    ): List<RemoteSearchCandidate> {
        val results = mutableListOf<RemoteSearchCandidate>()
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val urlBuilder = StringBuilder("https://photon.komoot.io/api/?q=$encodedQuery&limit=15")
            if (currentLocation != null) {
                urlBuilder.append("&lat=${currentLocation.latitude}&lon=${currentLocation.longitude}&location_bias_scale=0.35")
            }

            val request = Request.Builder()
                .url(urlBuilder.toString())
                .header("User-Agent", "NapStopApp/1.0 (${context.packageName})")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val bodyString = response.body?.string() ?: return emptyList()
                val root = JSONObject(bodyString)
                val features = root.optJSONArray("features") ?: return emptyList()

                for (i in 0 until features.length()) {
                    val feature = features.optJSONObject(i) ?: continue
                    val geometry = feature.optJSONObject("geometry") ?: continue
                    val coords = geometry.optJSONArray("coordinates") ?: continue
                    if (coords.length() < 2) continue

                    val lon = coords.optDouble(0, Double.NaN)
                    val lat = coords.optDouble(1, Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue

                    val props = feature.optJSONObject("properties") ?: continue
                    val rawName = props.optString("name", "")
                    val osmKey = props.optString("osm_key", "")
                    val osmValue = props.optString("osm_value", "")
                    val street = props.optString("street", "")
                    val houseNumber = props.optString("housenumber", "")
                    val district = props.optString("district", "")
                    val locality = props.optString("locality", "")
                    val city = props.optString("city", "")
                    val postcode = props.optString("postcode", "")
                    val state = props.optString("state", "")
                    val country = props.optString("country", "")

                    val addressMap = buildMap {
                        if (houseNumber.isNotBlank()) put("house_number", houseNumber)
                        if (street.isNotBlank()) put("road", street)
                        if (district.isNotBlank()) put("suburb", district)
                        if (locality.isNotBlank()) put("locality", locality)
                        if (city.isNotBlank()) put("city", city)
                        if (postcode.isNotBlank()) put("postcode", postcode)
                        if (state.isNotBlank()) put("state", state)
                        if (country.isNotBlank()) put("country", country)
                    }

                    val formatted = DestinationDisplayFormatter.format(
                        rawName = rawName,
                        className = osmKey,
                        typeName = osmValue,
                        extraTags = emptyMap(),
                        address = addressMap,
                        displayName = rawName
                    )

                    val richSubtitle = buildPoiFriendlySubtitle(
                        baseSubtitle = formatted.secondarySubtitle,
                        street = street,
                        primaryTitle = formatted.primaryTitle
                    )

                    val searchResult = SearchResult(
                        title = formatted.primaryTitle,
                        subtitle = richSubtitle,
                        geoPoint = GeoPoint(lat, lon),
                        category = formatted.category,
                        name = formatted.primaryTitle
                    )

                    results.add(
                        RemoteSearchCandidate(
                            result = searchResult,
                            providerImportance = 0.5,
                            isLocalSource = currentLocation != null
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // Best-effort provider; Nominatim & Geocoder remain active fallbacks
        }
        return results
    }

    private fun fetchNominatimResults(
        context: Context,
        query: String,
        currentLocation: GeoPoint?,
        boxDeltaDeg: Double,
        bounded: Boolean,
        limit: Int
    ): List<RemoteSearchCandidate> {
        val results = mutableListOf<RemoteSearchCandidate>()
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val urlBuilder = StringBuilder(
                "https://nominatim.openstreetmap.org/search?q=$encodedQuery&format=json&addressdetails=1&extratags=1&namedetails=1&limit=$limit"
            )

            if (currentLocation != null) {
                val minLon = currentLocation.longitude - boxDeltaDeg
                val maxLon = currentLocation.longitude + boxDeltaDeg
                val minLat = currentLocation.latitude - boxDeltaDeg
                val maxLat = currentLocation.latitude + boxDeltaDeg
                val boundedParam = if (bounded) 1 else 0
                urlBuilder.append("&viewbox=$minLon,$maxLat,$maxLon,$minLat&bounded=$boundedParam")
            }

            val request = Request.Builder()
                .url(urlBuilder.toString())
                .header("User-Agent", "NapStopApp/1.0 (${context.packageName})")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val bodyString = response.body?.string() ?: return emptyList()
                val jsonArray = JSONArray(bodyString)
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val lat = obj.optDouble("lat", Double.NaN)
                    val lon = obj.optDouble("lon", Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue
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

                    val richSubtitle = buildPoiFriendlySubtitle(
                        baseSubtitle = formatted.secondarySubtitle,
                        street = address["road"].orEmpty(),
                        primaryTitle = formatted.primaryTitle
                    )

                    val searchResult = SearchResult(
                        title = formatted.primaryTitle,
                        subtitle = richSubtitle,
                        geoPoint = geoPoint,
                        category = formatted.category,
                        name = formatted.primaryTitle
                    )

                    results.add(
                        RemoteSearchCandidate(
                            result = searchResult,
                            providerImportance = importance,
                            isLocalSource = bounded
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // Fall back cleanly to other providers
        }
        return results
    }

    private fun fetchGeocoderResults(
        context: Context,
        query: String,
        currentLocation: GeoPoint?
    ): List<RemoteSearchCandidate> {
        val results = mutableListOf<RemoteSearchCandidate>()
        try {
            val geocoder = Geocoder(context, Locale.getDefault())
            @Suppress("DEPRECATION")
            val addresses = if (currentLocation != null) {
                geocoder.getFromLocationName(
                    query,
                    5,
                    (currentLocation.latitude - 0.25).coerceIn(-90.0, 90.0),
                    (currentLocation.longitude - 0.25).coerceIn(-180.0, 180.0),
                    (currentLocation.latitude + 0.25).coerceIn(-90.0, 90.0),
                    (currentLocation.longitude + 0.25).coerceIn(-180.0, 180.0)
                ) ?: geocoder.getFromLocationName(query, 5)
            } else {
                geocoder.getFromLocationName(query, 5)
            }
            if (!addresses.isNullOrEmpty()) {
                for (address in addresses) {
                    val primary = address.featureName ?: address.thoroughfare ?: address.locality ?: query
                    val secondary = buildString {
                        if (!address.thoroughfare.isNullOrBlank() && address.thoroughfare != primary) {
                            append(address.thoroughfare)
                        }
                        if (!address.locality.isNullOrBlank() && address.locality != primary) {
                            if (isNotEmpty()) append(" · ")
                            append(address.locality)
                        }
                        if (!address.postalCode.isNullOrBlank()) {
                            if (isNotEmpty()) append(" ")
                            append(address.postalCode.split(" ").firstOrNull() ?: address.postalCode)
                        }
                    }.ifBlank { address.countryName.orEmpty() }

                    val searchResult = SearchResult(
                        title = primary,
                        subtitle = secondary,
                        geoPoint = GeoPoint(address.latitude, address.longitude),
                        category = DestinationCategory.POI,
                        name = primary
                    )
                    results.add(RemoteSearchCandidate(searchResult, 0.4, currentLocation != null))
                }
            }
        } catch (_: Exception) {
            // Ignore platform geocoder failures
        }
        return results
    }

    private fun buildPoiFriendlySubtitle(
        baseSubtitle: String,
        street: String,
        primaryTitle: String
    ): String {
        val cleanStreet = street.trim()
        if (cleanStreet.isBlank() ||
            primaryTitle.contains(cleanStreet, ignoreCase = true) ||
            baseSubtitle.contains(cleanStreet, ignoreCase = true)
        ) {
            return baseSubtitle
        }
        return if (baseSubtitle.isBlank()) {
            cleanStreet
        } else {
            "$cleanStreet · $baseSubtitle"
        }
    }

    private data class ScoredResult(
        val result: SearchResult,
        val score: Double
    )

    private fun computeRemoteRelevanceScore(
        query: String,
        result: SearchResult,
        providerImportance: Double,
        distanceMeters: Float?
    ): Double {
        val normQuery = normalizeForMatch(query)
        val normTitle = normalizeForMatch(result.title)
        val normSubtitle = normalizeForMatch(result.subtitle)

        // 1. Apostrophe- & punctuation-tolerant textual relevance (0.0 to 1.0)
        val textScore = when {
            normTitle == normQuery -> 1.0
            normTitle.startsWith(normQuery) -> 0.90
            normTitle.contains(normQuery) -> 0.78
            normQuery.split(" ").filter { it.isNotBlank() }.all { token ->
                normTitle.contains(token) || normSubtitle.contains(token)
            } -> 0.68
            normSubtitle.contains(normQuery) -> 0.55
            else -> 0.32
        }

        // 2. Transit priority bonus
        val transitBonus = when (result.category) {
            DestinationCategory.UNDERGROUND,
            DestinationCategory.ELIZABETH_LINE,
            DestinationCategory.DLR -> 0.08
            DestinationCategory.TRAIN_STATION -> 0.06
            DestinationCategory.BUS_STOP,
            DestinationCategory.TRAM_STOP -> 0.04
            else -> 0.0
        }

        val safeImportance = providerImportance.coerceIn(0.0, 1.0)

        // 3. Strong proximity-first curve whenever user GPS location is known
        return if (distanceMeters != null) {
            val distKm = distanceMeters / 1000.0
            // Smooth continuous curve strongly favoring closest real-world matches:
            // 200m -> 0.91, 500m -> 0.80, 1km -> 0.67, 2km -> 0.50, 5km -> 0.29, 20km -> 0.09
            val proximityScore = 1.0 / (1.0 + (distKm / 2.0))
            val veryCloseBonus = if (distKm <= 3.0) 0.05 else 0.0
            (proximityScore * 0.60) + (textScore * 0.28) + transitBonus + (safeImportance * 0.04) + veryCloseBonus
        } else {
            (textScore * 0.58) + (safeImportance * 0.24) + (transitBonus * 2.0)
        }
    }

    private fun computeLocalMatchRank(
        normQuery: String,
        queryTokens: List<String>,
        title: String,
        subtitle: String
    ): Int {
        val normTitle = normalizeForMatch(title)
        val normSubtitle = normalizeForMatch(subtitle)
        return when {
            normTitle == normQuery -> 4
            normTitle.startsWith(normQuery) -> 3
            normTitle.contains(normQuery) -> 2
            queryTokens.all { token -> normTitle.contains(token) || normSubtitle.contains(token) } -> 1
            else -> 0
        }
    }

    private fun isNearDuplicate(candidate: SearchResult, existing: List<SearchResult>): Boolean {
        val candidateTitle = normalizeForMatch(candidate.title)
        return existing.any { item ->
            val distMeters = distanceBetweenMeters(
                item.geoPoint.latitude,
                item.geoPoint.longitude,
                candidate.geoPoint.latitude,
                candidate.geoPoint.longitude
            )
            if (distMeters > 150f) return@any false
            val itemTitle = normalizeForMatch(item.title)
            itemTitle == candidateTitle ||
                (itemTitle.length >= 4 && candidateTitle.contains(itemTitle)) ||
                (candidateTitle.length >= 4 && itemTitle.contains(candidateTitle))
        }
    }

    internal fun normalizeForMatch(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace("'", "")
            .replace("’", "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    internal fun distanceBetweenMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val earthRadiusMeters = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (earthRadiusMeters * c).toFloat()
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
