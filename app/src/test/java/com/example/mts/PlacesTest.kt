package com.example.mts

import com.example.mts.data.AppJson
import com.example.mts.data.LatLng
import com.example.mts.data.OverpassResponse
import com.example.mts.data.PlaceKind
import com.example.mts.data.dishMatcher
import com.example.mts.data.dishWords
import com.example.mts.data.distanceMeters
import com.example.mts.data.overpassQuery
import com.example.mts.data.rankPlaces
import com.example.mts.ui.nearby.formatDistance
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    private val monas = LatLng(-6.1754, 106.8272)

    // Shaped like a real Overpass reply: a node, a way with a centre, an unnamed place and a duplicate.
    private val reply = AppJson.decodeFromString<OverpassResponse>(
        """
        {"elements": [
          {"type": "node", "id": 1, "lat": -6.1800, "lon": 106.8272,
           "tags": {"amenity": "restaurant", "name": "Warung Padang Sederhana", "cuisine": "indonesian;padang"}},
          {"type": "way", "id": 2, "center": {"lat": -6.1760, "lon": 106.8272},
           "tags": {"amenity": "fast_food", "name": "Nasi Goreng Kambing Kebon Sirih", "opening_hours": "17:00-02:00"}},
          {"type": "node", "id": 3, "lat": -6.1755, "lon": 106.8272, "tags": {"amenity": "cafe"}},
          {"type": "node", "id": 4, "lat": -6.1756, "lon": 106.8272, "tags": {"amenity": "cafe", "name": "Kopi Kenangan"}},
          {"type": "node", "id": 4, "lat": -6.1756, "lon": 106.8272, "tags": {"amenity": "cafe", "name": "Kopi Kenangan"}}
        ]}
        """,
    )

    @Test
    fun `queries look within the radius for the right kind of place`() {
        val food = overpassQuery(PlaceKind.FOOD, monas, 1500)
        assertTrue(food.startsWith("[out:json]"))
        assertTrue("around:1500,-6.1754,106.8272" in food)
        assertTrue("restaurant|fast_food|cafe|food_court" in food)
        assertTrue(food.endsWith("out center 400;"))

        val shop = overpassQuery(PlaceKind.SHOP, monas, 5000)
        assertTrue("supermarket" in shop && "marketplace" in shop)
        assertFalse("restaurant" in shop)
    }

    @Test
    fun `measures distance on the globe`() {
        // 0.0046 degrees of latitude is about 511 metres.
        assertEquals(511.5, distanceMeters(monas, LatLng(-6.1800, 106.8272)), 1.0)
        assertEquals(0.0, distanceMeters(monas, monas), 0.0)
    }

    @Test
    fun `keeps named places once, nearest first`() {
        val places = rankPlaces(reply, monas, dish = null)
        assertEquals(listOf("node/4", "way/2", "node/1"), places.map { it.id })
        val warung = places.last()
        assertEquals("restaurant", warung.category)
        assertEquals("indonesian, padang", warung.cuisine)
        assertEquals("17:00-02:00", places[1].openingHours)
    }

    @Test
    fun `places named after the dish come first`() {
        val places = rankPlaces(reply, monas, dish = "Resep Nasi Goreng Spesial")
        assertEquals("way/2", places.first().id)
        assertTrue(places.first().matchesDish)
        assertFalse(places.drop(1).any { it.matchesDish })
        // Every word must be in the name: "Nasi Uduk" is not "Nasi Goreng".
        assertEquals(listOf("nasi", "goreng"), dishWords("Resep Nasi Goreng Spesial"))
    }

    @Test
    fun `distance reads in metres, then kilometres`() {
        assertEquals("10 m", formatDistance(3.0, Locale.US))
        assertEquals("350 m", formatDistance(347.0, Locale.US))
        assertEquals("1.2 km", formatDistance(1_234.0, Locale.US))
        assertEquals("1,2 km", formatDistance(1_234.0, Locale.forLanguageTag("id")))
    }

    @Test
    fun `english recipe titles also find places under their local names`() {
        val friedRice = dishMatcher("Shrimp Fried Rice")
        assertTrue(friedRice.matches("Nasi Goreng Kambing Kebon Sirih", null))
        assertFalse(friedRice.matches("Nasi Uduk Ibu Yati", null))

        val meatballs = dishMatcher("Swedish Meatballs")
        assertTrue(meatballs.matches("Bakso Lapangan Tembak", null))

        val noodles = dishMatcher("Chicken Noodle Soup")
        assertTrue(noodles.matches("Mie Ayam Gajah Mada", null))
        // A place whose name says nothing, but whose cuisine tag does.
        assertTrue(noodles.matches("Golden Bowl", "chinese;noodle"))

        assertTrue(dishMatcher("Homemade Pizza Margherita").matches("Pizza Hut", "pizza"))
        assertTrue(dishMatcher("Gado-Gado").matches("Gado Gado Boplo", null))
        assertFalse(dishMatcher("Zucchini Chicken Omelette").matches("CFC", "chicken"))
    }
}
