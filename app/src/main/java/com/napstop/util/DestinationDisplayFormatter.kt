package com.napstop.util

enum class DestinationCategory {
    UNDERGROUND,
    ELIZABETH_LINE,
    DLR,
    TRAIN_STATION,
    BUS_STOP,
    TRAM_STOP,
    AIRPORT,
    FERRY,
    ADDRESS,
    POSTCODE,
    CITY,
    LANDMARK,
    POI
}

data class FormattedDestination(
    val primaryTitle: String,
    val secondarySubtitle: String,
    val category: DestinationCategory
)

object DestinationDisplayFormatter {

    private val PROVIDER_JUNK_REGEX = Regex(
        "(?i)\\b(Underground Ltd|Transport for London|TfL|Network Rail|National Rail Enquiries|KeolisAmey|Ltd|Plc)\\b"
    )

    fun format(
        rawName: String?,
        className: String?,
        typeName: String?,
        extraTags: Map<String, String>? = null,
        address: Map<String, String>? = null,
        displayName: String? = null
    ): FormattedDestination {
        val extra = extraTags ?: emptyMap()
        val addr = address ?: emptyMap()

        val network = extra["network"].orEmpty()
        val line = extra["line"].orEmpty()
        val operator = extra["operator"].orEmpty()
        val stationTag = extra["station"].orEmpty()
        val subwayTag = extra["subway"].orEmpty()
        val railwayTag = extra["railway"].orEmpty()
        val publicTransportTag = extra["public_transport"].orEmpty()

        // 1. Clean up base name
        var baseName = sanitizeName(rawName)
        if (baseName.isBlank()) {
            val houseNumber = addr["house_number"]
            val road = addr["road"]
            if (!road.isNullOrBlank() && !houseNumber.isNullOrBlank()) {
                baseName = "$houseNumber $road"
            } else if (!road.isNullOrBlank()) {
                baseName = road
            } else if (!displayName.isNullOrBlank()) {
                baseName = sanitizeName(displayName.split(",").firstOrNull())
            }
        }
        if (baseName.isBlank()) {
            baseName = "Location"
        }

        // 2. Identify Category & Refine Primary Title
        val category: DestinationCategory
        val primaryTitle: String

        when {
            // Elizabeth line
            containsIgnoreCase(network, "Elizabeth") || containsIgnoreCase(line, "Elizabeth") || containsIgnoreCase(operator, "Elizabeth") -> {
                category = DestinationCategory.ELIZABETH_LINE
                val clean = stripStationSuffixes(baseName)
                primaryTitle = "$clean Elizabeth Line Station"
            }
            // Underground / Subway
            containsIgnoreCase(network, "Underground") || containsIgnoreCase(network, "Subway") ||
                    containsIgnoreCase(network, "Metro") || stationTag == "subway" || subwayTag == "yes" ||
                    typeName == "subway_entrance" || typeName == "subway" -> {
                category = DestinationCategory.UNDERGROUND
                val clean = stripStationSuffixes(baseName)
                primaryTitle = "$clean Underground Station"
            }
            // DLR
            containsIgnoreCase(network, "Docklands Light Railway") || containsIgnoreCase(network, "DLR") ||
                    stationTag == "light_rail" || baseName.contains("DLR", ignoreCase = true) -> {
                category = DestinationCategory.DLR
                val clean = stripStationSuffixes(baseName.replace(Regex("(?i)\\bDLR\\b"), "").trim())
                primaryTitle = "$clean DLR Station"
            }
            // Tram
            typeName == "tram_stop" || railwayTag == "tram_stop" || extra["tram"] == "yes" -> {
                category = DestinationCategory.TRAM_STOP
                val clean = stripStationSuffixes(baseName)
                primaryTitle = if (clean.endsWith("Tram Stop", ignoreCase = true)) clean else "$clean Tram Stop"
            }
            // Bus Stop
            typeName == "bus_stop" || (className == "highway" && (typeName == "bus_stop" || typeName == "platform")) ||
                    publicTransportTag == "stop_position" && extra["bus"] == "yes" -> {
                category = DestinationCategory.BUS_STOP
                val clean = stripStationSuffixes(baseName)
                primaryTitle = if (clean.endsWith("Bus Stop", ignoreCase = true)) clean else "$clean Bus Stop"
            }
            // Train Station
            (className == "railway" && (typeName == "station" || typeName == "halt")) ||
                    railwayTag == "station" || containsIgnoreCase(network, "National Rail") -> {
                category = DestinationCategory.TRAIN_STATION
                val clean = stripStationSuffixes(baseName)
                primaryTitle = if (clean.endsWith("Station", ignoreCase = true)) clean else "$clean Station"
            }
            // Airport
            className == "aeroway" || typeName == "aerodrome" || typeName == "airport" -> {
                category = DestinationCategory.AIRPORT
                primaryTitle = baseName
            }
            // Ferry
            typeName == "ferry_terminal" || className == "ferry" -> {
                category = DestinationCategory.FERRY
                primaryTitle = if (baseName.endsWith("Ferry Terminal", ignoreCase = true) || baseName.endsWith("Pier", ignoreCase = true)) {
                    baseName
                } else {
                    "$baseName Ferry Terminal"
                }
            }
            // Postcode
            typeName == "postcode" || (className == "place" && typeName == "postcode") -> {
                category = DestinationCategory.POSTCODE
                primaryTitle = addr["postcode"] ?: baseName
            }
            // Street address
            !addr["house_number"].isNullOrBlank() && !addr["road"].isNullOrBlank() -> {
                category = DestinationCategory.ADDRESS
                primaryTitle = "${addr["house_number"]} ${addr["road"]}"
            }
            // City / Town
            className == "place" && (typeName in listOf("city", "town", "village", "municipality")) -> {
                category = DestinationCategory.CITY
                primaryTitle = baseName
            }
            // Landmarks / Tourist Attractions / Buildings
            className in listOf("tourism", "historic", "building", "amenity", "leisure", "office", "shop") -> {
                category = DestinationCategory.LANDMARK
                primaryTitle = baseName
            }
            else -> {
                category = DestinationCategory.POI
                primaryTitle = baseName
            }
        }

        // 3. Format Secondary Subtitle (Locality · City · Postcode)
        val secondarySubtitle = formatSubtitle(addr, primaryTitle, category)

        return FormattedDestination(
            primaryTitle = primaryTitle,
            secondarySubtitle = secondarySubtitle,
            category = category
        )
    }

    private fun formatSubtitle(
        addr: Map<String, String>,
        primaryTitle: String,
        category: DestinationCategory
    ): String {
        val rawCity = addr["city"] ?: addr["town"] ?: addr["municipality"] ?: addr["village"] ?: addr["borough"] ?: addr["county"].orEmpty()
        val city = normalizeCity(rawCity)

        val postcode = addr["postcode"].orEmpty().trim()
        val outwardPostcode = extractOutwardCode(postcode)

        val country = addr["country"].orEmpty()
        val state = addr["state"].orEmpty()

        // If this is a city itself (e.g. primaryTitle is "London")
        if (category == DestinationCategory.CITY || primaryTitle.equals(city, ignoreCase = true)) {
            val locationParts = mutableListOf<String>()
            if (state.isNotBlank() && !state.equals(city, ignoreCase = true)) {
                locationParts.add(state)
            }
            if (country.isNotBlank()) {
                locationParts.add(country)
            }
            return if (locationParts.isNotEmpty()) locationParts.joinToString(", ") else "City"
        }

        // For stations, addresses, landmarks, postcodes: prefer "City OutwardCode"
        val subtitleParts = mutableListOf<String>()
        if (city.isNotBlank()) {
            subtitleParts.add(city)
        }
        if (outwardPostcode.isNotBlank()) {
            subtitleParts.add(outwardPostcode)
        }

        if (subtitleParts.isNotEmpty()) {
            return subtitleParts.joinToString(" ")
        }

        // Fallback: state or country
        val fallbackParts = listOfNotNull(
            state.takeIf { it.isNotBlank() },
            country.takeIf { it.isNotBlank() }
        )
        return if (fallbackParts.isNotEmpty()) fallbackParts.joinToString(", ") else ""
    }

    private fun normalizeCity(city: String): String {
        return when {
            city.contains("Greater London", ignoreCase = true) -> "London"
            city.contains("London Borough of", ignoreCase = true) -> "London"
            city.contains("City of Westminster", ignoreCase = true) -> "London"
            else -> city
        }
    }

    private fun extractOutwardCode(postcode: String): String {
        if (postcode.isBlank()) return ""
        // Handles UK postcodes like "E14 5AB" -> "E14", "SW1A 1AA" -> "SW1A"
        val parts = postcode.split(" ")
        if (parts.size >= 2) {
            return parts[0]
        }
        // If single token without space e.g. "E145AB", extract alphanumeric prefix
        val match = Regex("^([A-Z]{1,2}[0-9][0-9A-Z]?)").find(postcode.uppercase())
        if (match != null) {
            return match.value
        }
        // For US zip codes e.g. "94103-1234" -> "94103"
        return postcode.split("-").firstOrNull() ?: postcode
    }

    private fun stripStationSuffixes(name: String): String {
        var clean = name
        clean = clean.replace(Regex("(?i)\\b(Underground Station|Station|Metro Station|Subway Station)\\b"), "").trim()
        clean = clean.replace(Regex(",.*$"), "").trim() // Remove trailing qualifiers
        return clean.trimEnd(',', '-', ' ')
    }

    private fun sanitizeName(name: String?): String {
        if (name == null) return ""
        var cleaned = PROVIDER_JUNK_REGEX.replace(name, "").trim()
        cleaned = cleaned.replace(Regex("\\s+"), " ")
        cleaned = cleaned.trim(',', '-', ' ')
        return cleaned
    }

    private fun containsIgnoreCase(source: String, target: String): Boolean {
        return source.contains(target, ignoreCase = true)
    }
}
