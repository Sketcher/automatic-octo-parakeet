package sk.colaakcie.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import sk.colaakcie.app.logic.DealFilter
import sk.colaakcie.app.model.CandidateDeal
import sk.colaakcie.app.model.Deal
import sk.colaakcie.app.model.OcrStatus
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class CachedOcrEntry(
    val rawText: String,
    val detectedVolume: String?,
)

data class SourceOcrCounts(
    var ocrChecked: Int = 0,
    var ocrRescuedVolume: Int = 0,
    var rejectedNonTargetVolume: Int = 0,
    var rejectedUnknownVolume: Int = 0,
    var matchedFinal: Int = 0,
    val sampleLines: MutableList<String> = mutableListOf(),
)

data class OcrOutcome(
    val deals: List<Deal>,
    val ocrStatus: OcrStatus,
    val perSourceCounts: Map<String, SourceOcrCounts>,
)

class OcrEngine(private val httpClient: OkHttpClient) {

    private val recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val cache = ConcurrentHashMap<String, CachedOcrEntry>()

    suspend fun filterAndEnrich(
        candidates: List<CandidateDeal>,
        ocrEnabled: Boolean,
    ): OcrOutcome = withContext(Dispatchers.IO) {
        if (!ocrEnabled) {
            return@withContext resolveWithoutOcr(
                candidates = candidates,
                status = OcrStatus(
                    enabled = false,
                    available = true,
                    message = "OCR je vypnuté v nastaveniach.",
                ),
            )
        }

        val imageResults = ConcurrentHashMap<String, Result<CachedOcrEntry>>()
        var cacheHits = 0
        val toFetch = mutableListOf<Pair<String, String>>()
        val queued = HashSet<String>()

        for (c in candidates) {
            val imgUrl = c.imageUrl ?: continue
            val hit = cache[imgUrl]
            if (hit != null) {
                if (!imageResults.containsKey(imgUrl)) {
                    imageResults[imgUrl] = Result.success(hit)
                    cacheHits++
                }
            } else if (queued.add(imgUrl)) {
                toFetch.add(Pair(imgUrl, c.pageUrl))
            }
        }

        val semaphore = Semaphore(3)
        var imagesScanned = 0
        var ocrErrors = 0

        val fetchedList = coroutineScope {
            toFetch.map { (imgUrl, referer) ->
                async {
                    semaphore.withPermit {
                        imgUrl to scanSingleImage(imgUrl, referer)
                    }
                }
            }.awaitAll()
        }

        for ((imgUrl, result) in fetchedList) {
            if (result.isSuccess) {
                imagesScanned++
                result.getOrNull()?.let { cache[imgUrl] = it }
            } else {
                ocrErrors++
            }
            imageResults[imgUrl] = result
        }

        var volumesRescued = 0
        var volumesConfirmed = 0
        val finalDeals = mutableListOf<Deal>()
        val perSource = mutableMapOf<String, SourceOcrCounts>()

        for (c in candidates) {
            val counts = perSource.getOrPut(c.sourceId) { SourceOcrCounts() }
            val imgRes = c.imageUrl?.let { imageResults[it] }

            var ocrVol: String? = null
            var ocrExcerpt: String? = null
            var ocrErr: String? = null

            if (imgRes != null) {
                counts.ocrChecked++
                val entry = imgRes.getOrNull()
                if (entry != null) {
                    ocrVol = entry.detectedVolume
                    ocrExcerpt = entry.rawText.ifEmpty { null }?.let { DealFilter.truncateChars(it, 90) }
                } else {
                    ocrErr = imgRes.exceptionOrNull()?.message ?: "chyba OCR"
                }
            }

            // Rozhodovacie pravidlo:
            // 1) Text uvádza cieľový objem (1,5 l / 2 l) -> prijmi (označ text + OCR pri zhode).
            // 2) Text explicitne uvádza iný objem (napr. 0,33 l / 330 ml) -> vyraď.
            // 3) Text objem neuvádza -> doplň z ML Kit OCR.
            val resolved: Pair<String, String>? = when {
                c.textIsTargetVolume && c.textVolume != null -> {
                    if (ocrVol == c.textVolume) {
                        volumesConfirmed++
                        Pair(c.textVolume, "text + OCR")
                    } else {
                        Pair(c.textVolume, "text")
                    }
                }

                c.textVolume != null -> {
                    counts.rejectedNonTargetVolume++
                    null
                }

                ocrVol != null -> {
                    counts.ocrRescuedVolume++
                    volumesRescued++
                    Pair(ocrVol, "OCR")
                }

                else -> {
                    counts.rejectedUnknownVolume++
                    null
                }
            }

            if (counts.sampleLines.size < 8) {
                val statusTag = when {
                    resolved != null -> "PRIJATÉ (${resolved.first} cez ${resolved.second})"
                    c.textVolume != null -> "VYRADENÉ (iný objem v texte: ${c.textVolume})"
                    else -> "VYRADENÉ (objem nenájdený ani cez OCR)"
                }
                val ocrDbg = when {
                    ocrErr != null -> "chyba: $ocrErr"
                    ocrExcerpt != null -> "vol=${ocrVol ?: "-"}, text="$ocrExcerpt""
                    c.imageUrl == null -> "bez obrázka"
                    else -> "prázdny OCR výstup"
                }
                counts.sampleLines.add(
                    "[${c.store}] ${DealFilter.truncateChars(c.productName, 60)} | " +
                        "${String.format(Locale.forLanguageTag("sk-SK"), "%.2f", c.priceEur)} € | ${c.brand} | " +
                        "text_vol=${c.textVolume ?: "-"} | OCR($ocrDbg) -> $statusTag",
                )
            }

            if (resolved != null) {
                counts.matchedFinal++
                finalDeals.add(
                    Deal(
                        store = c.store,
                        brand = c.brand,
                        productName = c.productName,
                        volume = resolved.first,
                        volumeSource = resolved.second,
                        priceEur = c.priceEur,
                        validFrom = c.validFrom,
                        validTo = c.validTo,
                        sourceName = c.sourceName,
                        sourceUrl = c.sourceUrl,
                        imageUrl = c.imageUrl,
                        ocrExcerpt = ocrExcerpt,
                        parseStrategy = c.parseStrategy,
                    ),
                )
            }
        }

        val errPart = if (ocrErrors > 0) ", chyby obrázkov: $ocrErrors" else ""
        val status = OcrStatus(
            enabled = true,
            available = true,
            imagesScanned = imagesScanned,
            cacheHits = cacheHits,
            volumesRescuedByOcr = volumesRescued,
            volumesConfirmedByOcr = volumesConfirmed,
            errors = ocrErrors,
            message = "ML Kit OCR aktívne (offline v mobile) • nové skeny: $imagesScanned, " +
                "cache: $cacheHits, doplnené objemy: $volumesRescued, potvrdené: $volumesConfirmed$errPart",
        )

        OcrOutcome(
            deals = finalDeals,
            ocrStatus = status,
            perSourceCounts = perSource,
        )
    }

    private fun resolveWithoutOcr(
        candidates: List<CandidateDeal>,
        status: OcrStatus,
    ): OcrOutcome {
        val finalDeals = mutableListOf<Deal>()
        val perSource = mutableMapOf<String, SourceOcrCounts>()

        for (c in candidates) {
            val counts = perSource.getOrPut(c.sourceId) { SourceOcrCounts() }
            if (c.textIsTargetVolume && c.textVolume != null) {
                counts.matchedFinal++
                finalDeals.add(
                    Deal(
                        store = c.store,
                        brand = c.brand,
                        productName = c.productName,
                        volume = c.textVolume,
                        volumeSource = "text",
                        priceEur = c.priceEur,
                        validFrom = c.validFrom,
                        validTo = c.validTo,
                        sourceName = c.sourceName,
                        sourceUrl = c.sourceUrl,
                        imageUrl = c.imageUrl,
                        ocrExcerpt = null,
                        parseStrategy = c.parseStrategy,
                    ),
                )
            } else if (c.textVolume != null) {
                counts.rejectedNonTargetVolume++
            } else {
                counts.rejectedUnknownVolume++
            }
        }

        return OcrOutcome(finalDeals, status, perSource)
    }

    private suspend fun scanSingleImage(imageUrl: String, referer: String): Result<CachedOcrEntry> {
        return runCatching {
            val req = Request.Builder()
                .url(imageUrl)
                .header("Referer", referer)
                .header("Accept", "image/webp,image/png,image/jpeg,*/*")
                .build()

            val imgClient = httpClient.newBuilder()
                .callTimeout(12, TimeUnit.SECONDS)
                .build()

            val bytes = imgClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                resp.body?.bytes() ?: error("Prázdna odpoveď")
            }

            if (bytes.isEmpty() || bytes.size > 6 * 1024 * 1024) {
                error("Neplatná veľkosť obrázka (${bytes.size} B)")
            }

            val rawBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: error("Dekódovanie obrázka zlyhalo")

            // Zväčšenie malých náhľadov (ML Kit odporúča znaky >= 16x16 px)
            val workingBitmap: Bitmap = if (rawBitmap.width in 1 until 700) {
                val scale = (1000.0 / rawBitmap.width.toDouble()).coerceIn(1.5, 3.0)
                val newW = (rawBitmap.width * scale).roundToInt().coerceAtMost(1600)
                val newH = (rawBitmap.height * scale).roundToInt().coerceAtMost(1600)
                Bitmap.createScaledBitmap(rawBitmap, newW, newH, true)
            } else {
                rawBitmap
            }

            try {
                val inputImage = InputImage.fromBitmap(workingBitmap, 0)
                val recognized = recognizer.process(inputImage).await()
                val text = DealFilter.collapseWs(recognized.text)
                val vol = DealFilter.detectTargetVolumeOcr(text)
                CachedOcrEntry(rawText = text, detectedVolume = vol)
            } finally {
                if (workingBitmap !== rawBitmap) {
                    workingBitmap.recycle()
                }
                rawBitmap.recycle()
            }
        }
    }

    fun close() {
        runCatching { recognizer.close() }
    }
}
