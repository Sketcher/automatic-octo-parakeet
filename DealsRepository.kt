package sk.colaakcie.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import sk.colaakcie.app.model.AppConfig
import sk.colaakcie.app.model.CandidateDeal
import sk.colaakcie.app.model.DealsSnapshot
import sk.colaakcie.app.model.FilterStats
import sk.colaakcie.app.model.SourceConfig
import sk.colaakcie.app.model.SourceStatus
import java.time.LocalDateTime
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

class DealsRepository {

    companion object {
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val ocrEngine = OcrEngine(httpClient)

    suspend fun fetchDeals(config: AppConfig): DealsSnapshot = withContext(Dispatchers.IO) {
        val maxPages = config.maxPagesPerSource.coerceIn(1, 30)
        val enabledSources = config.sources.filter { it.enabled }

        val sourceResults = coroutineScope {
            enabledSources.map { src ->
                async {
                    fetchSourcePaginated(
                        src = src,
                        requireValidFrom = config.requireValidFrom,
                        maxPages = maxPages,
                    )
                }
            }.awaitAll()
        }

        val allCandidates = mutableListOf<CandidateDeal>()
        val allStatuses = mutableListOf<SourceStatus>()
        for ((cands, status) in sourceResults) {
            allCandidates.addAll(cands)
            allStatuses.add(status)
        }

        val dedupedCandidates = HtmlParser.dedupCandidates(allCandidates)

        val ocrOutcome = ocrEngine.filterAndEnrich(
            candidates = dedupedCandidates,
            ocrEnabled = config.ocrEnabled,
        )

        val finalDeals = HtmlParser.dedupDeals(ocrOutcome.deals)

        val updatedStatuses = allStatuses.map { st ->
            val counts = ocrOutcome.perSourceCounts[st.id]
            val mergedStats = if (counts != null) {
                st.stats.copy(
                    ocrChecked = counts.ocrChecked,
                    ocrRescuedVolume = counts.ocrRescuedVolume,
                    rejectedNonTargetVolume = counts.rejectedNonTargetVolume,
                    rejectedUnknownVolume = counts.rejectedUnknownVolume,
                    matchedFinal = counts.matchedFinal,
                )
            } else {
                st.stats
            }
            val found = mergedStats.matchedFinal
            val msg = if (!st.ok) {
                st.message
            } else if (found > 0) {
                "OK (${mergedStats.pagesFetched} str.): $found akcií 1,5 l / 2 l v 5 obchodoch (OCR doplnilo: ${mergedStats.ocrRescuedVolume})"
            } else {
                "OK (${mergedStats.pagesFetched} str.): 0 akcií 1,5 l / 2 l v 5 obchodoch " +
                    "(kandidáti z 5 obchodov: ${mergedStats.targetStoreCurrent}, iný objem: ${mergedStats.rejectedNonTargetVolume}, " +
                    "neznámy objem ani cez OCR: ${mergedStats.rejectedUnknownVolume})"
            }

            st.copy(
                stats = mergedStats,
                dealsFound = found,
                message = msg,
                sampleCards = counts?.sampleLines?.toList() ?: emptyList(),
            )
        }.sortedBy { it.name }

        DealsSnapshot(
            updatedAt = LocalDateTime.now(),
            ocr = ocrOutcome.ocrStatus,
            deals = finalDeals,
            statuses = updatedStatuses,
        )
    }

    private data class PageResponse(
        val statusCode: Int,
        val finalUrl: String,
        val contentType: String?,
        val body: String,
    )

    private fun fetchSinglePage(url: String): Result<PageResponse> = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.8,*/*;q=0.7")
            .header("Accept-Language", "sk-SK,sk;q=0.9,cs;q=0.8,en;q=0.7")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val code = resp.code
            val finalUrl = resp.request.url.toString()
            val contentType = resp.header("Content-Type")
            val body = resp.body?.string() ?: ""
            PageResponse(code, finalUrl, contentType, body)
        }
    }

    private suspend fun fetchSourcePaginated(
        src: SourceConfig,
        requireValidFrom: Boolean,
        maxPages: Int,
    ): Pair<List<CandidateDeal>, SourceStatus> {
        val rootUrl = src.url.trim()
        val visited = HashSet<String>()
        val priorityQueue = ArrayDeque<Pair<String, String?>>()
        val pageQueue = ArrayDeque<Pair<String, String?>>()
        priorityQueue.addLast(Pair(rootUrl, null))

        val aggregatedCandidates = mutableListOf<CandidateDeal>()
        val fetchedUrls = mutableListOf<String>()
        val discoveredLinks = mutableListOf<String>()
        val strategies = HashSet<String>()

        var pagesFetched = 0
        var rawCandidates = 0
        var matchedBrand = 0
        var rejectedOtherStore = 0
        var targetStoreCurrent = 0

        var firstHttpStatus: Int? = null
        var totalBytes = 0
        var firstTitle: String? = null
        var anyAntiBot = false
        var rootError: String? = null

        while (fetchedUrls.size < maxPages) {
            val next = priorityQueue.pollFirst() ?: pageQueue.pollFirst() ?: break
            val (url, storeHint) = next
            if (!visited.add(url)) continue

            if (fetchedUrls.isNotEmpty()) {
                delay(120)
            }

            val isFirst = fetchedUrls.isEmpty()
            val res = fetchSinglePage(url)
            if (res.isFailure) {
                if (isFirst) {
                    rootError = "Sieťová chyba: ${res.exceptionOrNull()?.message ?: "neznáma chyba"}"
                    break
                }
                continue
            }

            val page = res.getOrThrow()
            visited.add(page.finalUrl)
            fetchedUrls.add(page.finalUrl)
            totalBytes += page.body.toByteArray(Charsets.UTF_8).size

            if (isFirst) {
                firstHttpStatus = page.statusCode
            }

            if (page.statusCode !in 200..299) {
                if (isFirst) {
                    rootError = "HTTP ${page.statusCode}"
                    break
                }
                continue
            }

            val parsed = HtmlParser.parseResponse(
                body = page.body,
                contentType = page.contentType,
                source = src,
                finalUrl = page.finalUrl,
                rootUrl = rootUrl,
                requireValidFrom = requireValidFrom,
                storeHint = storeHint,
                discoverStoreFilters = isFirst,
            )

            if (isFirst) firstTitle = parsed.pageTitle
            if (parsed.antiBotDetected) anyAntiBot = true
            if (parsed.strategyUsed != "none") strategies.add(parsed.strategyUsed)

            pagesFetched++
            rawCandidates += parsed.stats.rawCandidates
            matchedBrand += parsed.stats.matchedBrand
            rejectedOtherStore += parsed.stats.rejectedOtherStore
            targetStoreCurrent += parsed.stats.targetStoreCurrent

            for (d in parsed.discoveredLinks) {
                if (discoveredLinks.size < 25 && !discoveredLinks.contains(d)) {
                    discoveredLinks.add(d)
                }
            }
            for ((sfUrl, sfStore) in parsed.storeFilterUrls) {
                if (!visited.contains(sfUrl)) {
                    priorityQueue.addLast(Pair(sfUrl, sfStore))
                }
            }
            for (pgUrl in parsed.paginationUrls) {
                if (!visited.contains(pgUrl)) {
                    pageQueue.addLast(Pair(pgUrl, storeHint))
                }
            }

            aggregatedCandidates.addAll(parsed.candidates)
        }

        val ok = rootError == null && firstHttpStatus != null && firstHttpStatus in 200..299 && !anyAntiBot
        val strategyUsed = if (strategies.isEmpty()) "none" else strategies.sorted().joinToString("+")
        val msg = when {
            rootError != null -> "Chyba zdroja: $rootError"
            anyAntiBot -> "Detegovaná anti-bot / JS challenge stránka."
            else -> "Spracované"
        }

        return Pair(
            aggregatedCandidates,
            SourceStatus(
                id = src.id,
                name = src.name,
                url = rootUrl,
                httpStatus = firstHttpStatus,
                bodyBytes = totalBytes,
                ok = ok,
                antiBotDetected = anyAntiBot,
                strategyUsed = strategyUsed,
                stats = FilterStats(
                    pagesFetched = pagesFetched,
                    rawCandidates = rawCandidates,
                    matchedBrand = matchedBrand,
                    rejectedOtherStore = rejectedOtherStore,
                    targetStoreCurrent = targetStoreCurrent,
                ),
                dealsFound = 0,
                message = msg,
                pageTitle = firstTitle,
                fetchedUrls = fetchedUrls,
                discoveredLinks = discoveredLinks,
            ),
        )
    }

    fun close() {
        ocrEngine.close()
    }
}
