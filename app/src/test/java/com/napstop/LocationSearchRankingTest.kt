package com.napstop

import com.napstop.util.DestinationCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.util.GeoPoint

class LocationSearchRankingTest {

    // Willesden Green, London reference position
    private val userHome = GeoPoint(51.5492, -0.2215)

    @Test
    fun savedStopsAndPreviouslyUsedStopsAppearFirst() {
        val savedStop = SavedAlarm(
            id = 1,
            name = "Sainsbury's Home Stop",
            latitude = 51.5510,
            longitude = -0.2230,
            radius = 250f,
            category = StopCategory.HOME.name
        )
        val recentStop = RecentSearch(
            queryKey = "sainsbury's kilburn",
            title = "Sainsbury's Kilburn",
            subtitle = "Kilburn High Road · London NW6",
            latitude = 51.5430,
            longitude = -0.2000
        )
        val remoteClosest = RemoteSearchCandidate(
            result = SearchResult(
                title = "Sainsbury's Local",
                subtitle = "Walm Lane · London NW2",
                geoPoint = GeoPoint(51.5498, -0.2219),
                category = DestinationCategory.LANDMARK
            ),
            providerImportance = 0.6,
            isLocalSource = true
        )

        val ranked = LocationSearchHelper.rankAndMergeResults(
            query = "sainsbury",
            savedAlarms = listOf(savedStop),
            recentSearches = listOf(recentStop),
            remoteCandidates = listOf(remoteClosest),
            currentLocation = userHome
        )

        assertEquals(3, ranked.size)
        assertTrue(ranked[0].isSavedStop)
        assertEquals("Sainsbury's Home Stop", ranked[0].title)
        assertEquals(250f, ranked[0].savedRadiusMeters)

        assertTrue(ranked[1].isRecentStop)
        assertEquals("Sainsbury's Kilburn", ranked[1].title)

        assertEquals("Sainsbury's Local", ranked[2].title)
        assertNotNull(ranked[2].distanceMeters)
    }

    @Test
    fun proximityFirstRanksNearestBranchAboveDistantHigherImportanceBranches() {
        val nearBranch = RemoteSearchCandidate(
            result = SearchResult(
                title = "Sainsbury's Local",
                subtitle = "Walm Lane · London NW2",
                geoPoint = GeoPoint(51.5505, -0.2220), // ~150m away
                category = DestinationCategory.LANDMARK
            ),
            providerImportance = 0.25,
            isLocalSource = true
        )
        val midBranch = RemoteSearchCandidate(
            result = SearchResult(
                title = "Sainsbury's",
                subtitle = "Kilburn · London NW6",
                geoPoint = GeoPoint(51.5430, -0.1990), // ~1.7km away
                category = DestinationCategory.LANDMARK
            ),
            providerImportance = 0.70,
            isLocalSource = true
        )
        val farSuperstore = RemoteSearchCandidate(
            result = SearchResult(
                title = "Sainsbury's Superstore",
                subtitle = "Camden · London NW1",
                geoPoint = GeoPoint(51.5425, -0.1435), // ~5.5km away
                category = DestinationCategory.LANDMARK
            ),
            providerImportance = 0.95,
            isLocalSource = false
        )

        val ranked = LocationSearchHelper.rankAndMergeResults(
            query = "sainsbury",
            savedAlarms = emptyList(),
            recentSearches = emptyList(),
            remoteCandidates = listOf(farSuperstore, midBranch, nearBranch),
            currentLocation = userHome
        )

        assertEquals(3, ranked.size)
        assertEquals("Sainsbury's Local", ranked[0].title)
        assertEquals("Sainsbury's", ranked[1].title)
        assertEquals("Sainsbury's Superstore", ranked[2].title)
        assertTrue((ranked[0].distanceMeters ?: Float.MAX_VALUE) < (ranked[1].distanceMeters ?: 0f))
        assertTrue((ranked[1].distanceMeters ?: Float.MAX_VALUE) < (ranked[2].distanceMeters ?: 0f))
    }

    @Test
    fun nearDuplicatesAcrossProvidersAreMergedCleanly() {
        val savedSainsbury = SavedAlarm(
            id = 2,
            name = "Sainsbury's Local",
            latitude = 51.5505,
            longitude = -0.2220,
            radius = 300f
        )
        val photonCopy = RemoteSearchCandidate(
            result = SearchResult(
                title = "Sainsbury's Local",
                subtitle = "Walm Lane · London NW2",
                geoPoint = GeoPoint(51.5506, -0.2221), // ~13m from saved stop
                category = DestinationCategory.LANDMARK
            ),
            providerImportance = 0.5,
            isLocalSource = true
        )
        val nominatimCopy = RemoteSearchCandidate(
            result = SearchResult(
                title = "Sainsbury's Local",
                subtitle = "London NW2",
                geoPoint = GeoPoint(51.55055, -0.22205),
                category = DestinationCategory.LANDMARK
            ),
            providerImportance = 0.4,
            isLocalSource = true
        )

        val ranked = LocationSearchHelper.rankAndMergeResults(
            query = "sainsbury",
            savedAlarms = listOf(savedSainsbury),
            recentSearches = emptyList(),
            remoteCandidates = listOf(photonCopy, nominatimCopy),
            currentLocation = userHome
        )

        assertEquals(1, ranked.size)
        assertTrue(ranked.first().isSavedStop)
    }

    @Test
    fun normalizeForMatchHandlesApostrophesAndPunctuation() {
        assertEquals("sainsburys local", LocationSearchHelper.normalizeForMatch("Sainsbury's Local"))
        assertEquals("kings cross", LocationSearchHelper.normalizeForMatch("King’s Cross"))
    }
}
