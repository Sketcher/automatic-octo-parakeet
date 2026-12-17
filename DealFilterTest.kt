package sk.colaakcie.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sk.colaakcie.app.logic.DealFilter
import java.time.LocalDate

class DealFilterTest {

    @Test
    fun strictStoreRejectsCoopKonradMetro() {
        assertNull(
            DealFilter.detectStrictTargetStore(
                visibleText = "COOP Jednota 17.12. - 24.12.2026 1,49 € Coca-Cola 2 l",
                metaText = "billa lidl",
                storeHint = "Billa",
            ),
        )
        assertNull(
            DealFilter.detectStrictTargetStore(
                visibleText = "KON-RAD 1.12. - 31.12.2026 1,29 € Pepsi 2 l",
                metaText = "",
                storeHint = "Lidl",
            ),
        )
        assertNull(
            DealFilter.detectStrictTargetStore(
                visibleText = "Metro 9.12. - 31.12.2026 0,64 € Coca-cola",
                metaText = "",
                storeHint = null,
            ),
        )
        assertEquals(
            "Biedronka",
            DealFilter.detectStrictTargetStore(
                visibleText = "Biedronka 17.12. - 24.12.2026 1,39 € Coca-Cola 2 l",
                metaText = "",
                storeHint = null,
            ),
        )
        assertEquals(
            "Kaufland",
            DealFilter.detectStrictTargetStore(
                visibleText = "Kaufland 17.12. - 23.12.2026 1,49 € Pepsi 1,5 l",
                metaText = "",
                storeHint = null,
            ),
        )
    }

    @Test
    fun volumeAndOcrVariants() {
        assertEquals("1,5 l", DealFilter.detectTargetVolume("Coca-Cola 1,5 l PET"))
        assertEquals("2 l", DealFilter.detectTargetVolume("Pepsi 2 litre"))
        assertEquals("1,5 l", DealFilter.detectTargetVolume("Pepsi 1500 ml"))
        assertNull(DealFilter.detectTargetVolume("Coca-Cola 0,33 l"))
        assertNull(DealFilter.detectTargetVolume("Coca-Cola 2,25 l"))

        assertEquals("1,5 l", DealFilter.detectTargetVolumeOcr("Coca-Cola 1,5 I PET"))
        assertEquals("2 l", DealFilter.detectTargetVolumeOcr("Pepsi 2,0 |"))
        assertNull(DealFilter.detectTargetVolumeOcr("Cena 1,50 €"))

        assertEquals(Pair("0,33 l", false), DealFilter.detectAnyVolume("Coca-Cola 0,33 l"))
        assertEquals(Pair("330 ml", false), DealFilter.detectAnyVolume("Coca-Cola Zero 330 ml"))
        assertEquals(Pair("2 l", true), DealFilter.detectAnyVolume("Pepsi Max 2l"))
    }

    @Test
    fun priceSkipsUnitAndDiscount() {
        assertEquals(1.98, DealFilter.extractPriceEur("0,99 €/l • Cena 1,98 €")!!, 0.001)
        assertEquals(1.49, DealFilter.extractPriceEur("Zľava -0,80 € • Teraz 1 , 49 € • Pôvodne 2,29 €")!!, 0.001)
        assertEquals(1.69, DealFilter.extractPriceEur("Pepsi 2 l 1 69 €")!!, 0.001)
        assertEquals(1.98, DealFilter.extractPriceEur("€0,99/l  €1,98")!!, 0.001)
    }

    @Test
    fun datesAndValidity() {
        val dec17 = LocalDate.of(2026, 12, 17)
        assertEquals(
            Pair(LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 23)),
            DealFilter.extractDates("od št 17.12. do st 23.12.", dec17),
        )
        assertEquals(
            Pair(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 3)),
            DealFilter.extractDates("Platí 28.12. – 3.1.", dec17),
        )
        assertEquals(
            Pair(null, LocalDate.of(2026, 12, 21)),
            DealFilter.extractDates("Platí ešte 4 dni", dec17),
        )
        assertTrue(
            DealFilter.isCurrentlyValid(
                LocalDate.of(2026, 12, 10),
                LocalDate.of(2026, 12, 20),
                requireValidFrom = true,
                today = dec17,
            ),
        )
        assertFalse(
            DealFilter.isCurrentlyValid(
                LocalDate.of(2026, 12, 18),
                LocalDate.of(2026, 12, 24),
                requireValidFrom = false,
                today = dec17,
            ),
        )
    }

    @Test
    fun resolveRelativeUrls() {
        assertEquals(
            "https://kompaszliav.sk/produkty/coca-cola?page=2",
            DealFilter.resolveUrl("https://kompaszliav.sk/produkty/coca-cola", "?page=2#top"),
        )
        assertEquals(
            "https://kompaszliav.sk/letak/kaufland-1",
            DealFilter.resolveUrl("https://kompaszliav.sk/produkty/pepsi", "/letak/kaufland-1"),
        )
    }
}
