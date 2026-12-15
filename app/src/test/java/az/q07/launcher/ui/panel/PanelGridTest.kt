package az.q07.launcher.ui.panel

import az.q07.launcher.data.City
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelGridTest {
    private val road = PanelGrid.defaults[0]

    @Test fun `standart ekranlarda vidjetler ust-uste dusmur`() {
        PanelGrid.defaults.forEach { s ->
            s.forEach { p ->
                assertTrue("$p", PanelGrid.fits(s, p, p))
                assertTrue("$p", (p.w to p.h) in p.type.sizes)
            }
        }
    }

    @Test fun `yazib oxuyanda eyni qalir`() = assertEquals(PanelGrid.defaults, PanelGrid.decode(PanelGrid.encode(PanelGrid.defaults)))

    @Test fun `bos ekran saxlanir, pozulmus yazi atilir`() {
        assertEquals(listOf(emptyList<Placed>(), emptyList(), emptyList()), PanelGrid.decode("||"))
        assertEquals(PanelGrid.defaults, PanelGrid.decode("xarab"))
        val s = PanelGrid.decode("YOXDUR,0,0,1,1;CLOCK,0,0,1,1;CLOCK,0,0,1,1;MAP,9,9,4,3;CLOCK,1,a,1,1||")[0]
        assertEquals(listOf(Placed(PanelWidget.CLOCK, 0, 0, 1, 1)), s)
    }

    @Test fun `kocurme`() {
        val clock = road.first { it.type == PanelWidget.CLOCK }
        val weather = road.first { it.type == PanelWidget.WEATHER }
        val swapped = PanelGrid.move(road, clock, weather.x, weather.y)!!
        assertEquals(clock.x, swapped.first { it.type == PanelWidget.WEATHER }.x)
        assertEquals(weather.x, swapped.first { it.type == PanelWidget.CLOCK }.x)
        assertNull(PanelGrid.move(road, clock, 3, 1))                       // xəritənin ortası
        assertNotNull(PanelGrid.move(listOf(clock), clock, 5, 3))
        assertNull(PanelGrid.move(listOf(clock), clock, 6, 3))
    }

    @Test fun `olcu ve elave etme`() {
        val clock = Placed(PanelWidget.CLOCK, 0, 0, 1, 1)
        assertEquals(2, PanelGrid.resize(listOf(clock), clock)!![0].w)
        assertNull(PanelGrid.add(road, PanelWidget.TYRES))                  // ekran doludur
        val two = PanelGrid.add(listOf(clock), PanelWidget.MAP)!!
        assertTrue(PanelGrid.fits(two, two[1], two[1]))
    }

    @Test fun `gece ve gunduz Baki`() {
        val baku = City("Bakı", 40.4093, 49.8671)
        val day = java.time.Instant.parse("2026-12-15T08:30:00Z").toEpochMilli()     // 12:30 yerli
        val night = java.time.Instant.parse("2026-12-15T14:30:00Z").toEpochMilli()   // 18:30 yerli
        assertTrue(sunAltitude(baku, day) in 20.0..30.0)
        assertTrue(sunAltitude(baku, night) < -5)
    }

    @Test fun `xerite hesabi`() {
        assertEquals(49.8671, Mercator.lon(Mercator.x(49.8671)), 1e-9)
        assertEquals(40.4093, Mercator.lat(Mercator.y(40.4093)), 1e-9)
    }
}
