package com.napstop

import com.napstop.util.DestinationCategory
import com.napstop.util.DestinationDisplayFormatter
import org.junit.Assert.assertEquals
import org.junit.Test

class DestinationDisplayFormatterTest {

    @Test
    fun `formats London Underground station accurately`() {
        val formatted = DestinationDisplayFormatter.format(
            rawName = "Canary Wharf, Underground Ltd",
            className = "railway",
            typeName = "station",
            extraTags = mapOf(
                "network" to "London Underground",
                "station" to "subway",
                "subway" to "yes"
            ),
            address = mapOf(
                "suburb" to "Canary Wharf",
                "city" to "Greater London",
                "postcode" to "E14 5NY"
            )
        )

        assertEquals("Canary Wharf Underground Station", formatted.primaryTitle)
        assertEquals("London E14", formatted.secondarySubtitle)
        assertEquals(DestinationCategory.UNDERGROUND, formatted.category)
    }

    @Test
    fun `formats Elizabeth Line station accurately`() {
        val formatted = DestinationDisplayFormatter.format(
            rawName = "Canary Wharf",
            className = "railway",
            typeName = "station",
            extraTags = mapOf(
                "network" to "Elizabeth line",
                "operator" to "Elizabeth line",
                "line" to "Elizabeth"
            ),
            address = mapOf(
                "suburb" to "Canary Wharf",
                "city" to "Greater London",
                "postcode" to "E14 5GQ"
            )
        )

        assertEquals("Canary Wharf Elizabeth Line Station", formatted.primaryTitle)
        assertEquals("London E14", formatted.secondarySubtitle)
        assertEquals(DestinationCategory.ELIZABETH_LINE, formatted.category)
    }

    @Test
    fun `formats DLR station accurately`() {
        val formatted = DestinationDisplayFormatter.format(
            rawName = "Canary Wharf",
            className = "railway",
            typeName = "station",
            extraTags = mapOf(
                "network" to "Docklands Light Railway",
                "station" to "light_rail"
            ),
            address = mapOf(
                "suburb" to "Canary Wharf",
                "city" to "Greater London",
                "postcode" to "E14 4QS"
            )
        )

        assertEquals("Canary Wharf DLR Station", formatted.primaryTitle)
        assertEquals("London E14", formatted.secondarySubtitle)
        assertEquals(DestinationCategory.DLR, formatted.category)
    }

    @Test
    fun `formats suburb Canary Wharf without station suffix`() {
        val formatted = DestinationDisplayFormatter.format(
            rawName = "Canary Wharf",
            className = "place",
            typeName = "suburb",
            address = mapOf(
                "suburb" to "Canary Wharf",
                "city" to "Greater London"
            )
        )

        assertEquals("Canary Wharf", formatted.primaryTitle)
        assertEquals("London", formatted.secondarySubtitle)
    }

    @Test
    fun `formats Manchester Piccadilly station`() {
        val formatted = DestinationDisplayFormatter.format(
            rawName = "Manchester Piccadilly",
            className = "railway",
            typeName = "station",
            extraTags = mapOf(
                "network" to "National Rail"
            ),
            address = mapOf(
                "city" to "Manchester",
                "postcode" to "M1 2PB"
            )
        )

        assertEquals("Manchester Piccadilly Station", formatted.primaryTitle)
        assertEquals("Manchester M1", formatted.secondarySubtitle)
        assertEquals(DestinationCategory.TRAIN_STATION, formatted.category)
    }

    @Test
    fun `formats street address with house number and road`() {
        val formatted = DestinationDisplayFormatter.format(
            rawName = "10 Downing Street",
            className = "office",
            typeName = "government",
            address = mapOf(
                "house_number" to "10",
                "road" to "Downing Street",
                "city" to "City of Westminster",
                "postcode" to "SW1A 2AA"
            )
        )

        assertEquals("10 Downing Street", formatted.primaryTitle)
        assertEquals("London SW1A", formatted.secondarySubtitle)
        assertEquals(DestinationCategory.ADDRESS, formatted.category)
    }

    @Test
    fun `formats city London accurately without redundant city name in subtitle`() {
        val formatted = DestinationDisplayFormatter.format(
            rawName = "London",
            className = "place",
            typeName = "city",
            address = mapOf(
                "city" to "London",
                "state" to "England",
                "country" to "United Kingdom"
            )
        )

        assertEquals("London", formatted.primaryTitle)
        assertEquals("England, United Kingdom", formatted.secondarySubtitle)
        assertEquals(DestinationCategory.CITY, formatted.category)
    }
}
