package sk.colaakcie.app.model

import java.time.LocalDate
import java.time.LocalDateTime

val ALLOWED_STORES = listOf("Billa", "Kaufland", "Tesco", "Lidl", "Biedronka")

data class SourceConfig(
    val id: String,
    val name: String,
    val url: String,
    val itemSelector: String? = null,
    val enabled: Boolean = true,
)

data class AppConfig(
    val sources: List<SourceConfig> = defaultSources(),
    val maxPagesPerSource: Int = 15,
    val requireValidFrom: Boolean = false,
    val ocrEnabled: Boolean = true,
) {
    companion object {
        fun defaultSources(): List<SourceConfig> = listOf(
            SourceConfig(
                id = "kompas-coca-cola",
                name = "Kompas zliav – Coca-Cola",
                url = "https://kompaszliav.sk/produkty/coca-cola",
                itemSelector = null,
                enabled = true,
            ),
            SourceConfig(
                id = "kompas-pepsi",
                name = "Kompas zliav – Pepsi",
                url = "https://kompaszliav.sk/produkty/pepsi",
                itemSelector = null,
                enabled = true,
            ),
        )
    }
}

data class CandidateDeal(
    val store: String,
    val brand: String,
    val productName: String,
    val textVolume: String?,
    val textIsTargetVolume: Boolean,
    val priceEur: Double,
    val validFrom: LocalDate?,
    val validTo: LocalDate,
    val sourceId: String,
    val sourceName: String,
    val sourceUrl: String,
    val pageUrl: String,
    val imageUrl: String?,
    val parseStrategy: String,
)

data class Deal(
    val store: String,
    val brand: String,
    val productName: String,
    val volume: String,
    val volumeSource: String,
    val priceEur: Double,
    val validFrom: LocalDate?,
    val validTo: LocalDate,
    val sourceName: String,
    val sourceUrl: String,
    val imageUrl: String?,
    val ocrExcerpt: String?,
    val parseStrategy: String,
)

data class OcrStatus(
    val enabled: Boolean = true,
    val available: Boolean = true,
    val imagesScanned: Int = 0,
    val cacheHits: Int = 0,
    val volumesRescuedByOcr: Int = 0,
    val volumesConfirmedByOcr: Int = 0,
    val errors: Int = 0,
    val message: String = "Čaká na prvé spustenie OCR",
)

data class FilterStats(
    val pagesFetched: Int = 0,
    val rawCandidates: Int = 0,
    val matchedBrand: Int = 0,
    val rejectedOtherStore: Int = 0,
    val targetStoreCurrent: Int = 0,
    val ocrChecked: Int = 0,
    val ocrRescuedVolume: Int = 0,
    val rejectedNonTargetVolume: Int = 0,
    val rejectedUnknownVolume: Int = 0,
    val matchedFinal: Int = 0,
)

data class SourceStatus(
    val id: String,
    val name: String,
    val url: String,
    val httpStatus: Int? = null,
    val bodyBytes: Int = 0,
    val ok: Boolean = false,
    val antiBotDetected: Boolean = false,
    val strategyUsed: String = "none",
    val stats: FilterStats = FilterStats(),
    val dealsFound: Int = 0,
    val message: String = "",
    val pageTitle: String? = null,
    val sampleCards: List<String> = emptyList(),
    val fetchedUrls: List<String> = emptyList(),
    val discoveredLinks: List<String> = emptyList(),
)

data class DealsSnapshot(
    val updatedAt: LocalDateTime? = null,
    val ocr: OcrStatus = OcrStatus(),
    val deals: List<Deal> = emptyList(),
    val statuses: List<SourceStatus> = emptyList(),
)
