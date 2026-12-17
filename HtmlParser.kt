package sk.colaakcie.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import sk.colaakcie.app.logic.DealFilter
import sk.colaakcie.app.model.ALLOWED_STORES
import sk.colaakcie.app.model.CandidateDeal
import sk.colaakcie.app.model.Deal
import sk.colaakcie.app.model.FilterStats
import sk.colaakcie.app.model.SourceConfig
import java.time.LocalDate
import kotlin.math.abs

data class ParseOutput(
    val candidates: List<CandidateDeal>,
    val stats: FilterStats,
    val strategyUsed: String,
    val antiBotDetected: Boolean,
    val pageTitle: String?,
    val storeFilterUrls: List<Pair<String, String>>,
    val paginationUrls: List<String>,
    val discoveredLinks: List<String>,
)

object HtmlParser {

    fun parseResponse(
        body: String,
        contentType: String?,
        source: SourceConfig,
        finalUrl: String,
        rootUrl: String,
        requireValidFrom: Boolean,
        storeHint: String?,
        discoverStoreFilters: Boolean,
    ): ParseOutput {
        val trimmed = body.trimStart()
        val looksJson = (contentType?.lowercase()?.contains("json") == true) ||
            trimmed.startsWith("{") ||
            trimmed.startsWith("[")

        if (looksJson) {
            val jsonVal = runCatching { JSONTokener(trimmed).nextValue() }.getOrNull()
            if (jsonVal is JSONObject || jsonVal is JSONArray) {
                val candidates = mutableListOf<CandidateDeal>()
                val counters = MutableStats()
                extractFromJsonValue(
                    value = jsonVal,
                    ctxStore = storeHint,
                    ctxFrom = null,
                    ctxTo = null,
                    source = source,
                    finalUrl = finalUrl,
                    requireValidFrom = requireValidFrom,
                    strategyLabel = "json",
                    out = candidates,
                    stats = counters,
                )
                return ParseOutput(
                    candidates = candidates,
                    stats = counters.toImmutable(),
                    strategyUsed = "json",
                    antiBotDetected = false,
                    pageTitle = null,
                    storeFilterUrls = emptyList(),
                    paginationUrls = emptyList(),
                    discoveredLinks = emptyList(),
                )
            }
        }

        val antiBot = detectAntiBot(body)
        val document = Jsoup.parse(body, finalUrl)
        val pageTitle = document.title().trim().ifEmpty { null }

        val candidates = mutableListOf<CandidateDeal>()
        val counters = MutableStats()
        val strategies = mutableListOf<String>()

        // 1) JSON-LD a embedded JSON skripty pred odstránením <script>
        val scripts = document.select(
            "script[type=application/ld+json], script#__NEXT_DATA__, script#__NUXT_DATA__, script[type=application/json]",
        )
        var jsonFound = 0
        for (script in scripts) {
            val raw = script.data().trim()
            if (raw.isEmpty()) continue
            val parsed = runCatching { JSONTokener(raw).nextValue() }.getOrNull() ?: continue
            if (parsed is JSONObject || parsed is JSONArray) {
                val before = candidates.size
                val label = if (script.attr("type") == "application/ld+json") "json-ld" else "embedded-json"
                extractFromJsonValue(
                    value = parsed,
                    ctxStore = storeHint,
                    ctxFrom = null,
                    ctxTo = null,
                    source = source,
                    finalUrl = finalUrl,
                    requireValidFrom = requireValidFrom,
                    strategyLabel = label,
                    out = candidates,
                    stats = counters,
                )
                if (candidates.size > before) {
                    jsonFound += candidates.size - before
                }
            }
        }
        if (jsonFound > 0) strategies.add("json-ld/embedded")

        // Odstráň neviditeľný kód, aby .text() vracal iba reálne viditeľný obsah
        document.select("script, style, noscript, svg, template").remove()

        val (storeFilterUrls, paginationUrls, discoveredLinks) = discoverLinks(
            document = document,
            finalUrl = finalUrl,
            rootUrl = rootUrl,
            discoverStoreFilters = discoverStoreFilters,
        )

        // 2) HTML extrakcia kariet
        val htmlBefore = candidates.size
        val customSelector = source.itemSelector?.trim()?.ifEmpty { null }
        val elements: List<Element> = if (customSelector != null) {
            runCatching { document.select(customSelector).toList() }.getOrDefault(emptyList())
        } else {
            findMinimalOfferCards(document)
        }

        val seenBlocks = HashSet<String>()
        for (el in elements) {
            val visible = DealFilter.collapseWs(el.text())
            if (visible.length < 10 || visible.length > 1400) continue

            val combined = collectElementMetadata(el, visible)
            if (!seenBlocks.add(combined)) continue

            counters.rawCandidates++

            val brand = DealFilter.detectBrand(combined) ?: continue
            counters.matchedBrand++

            val store = DealFilter.detectStrictTargetStore(
                visibleText = visible,
                metaText = combined,
                storeHint = storeHint,
            )
            if (store == null) {
                counters.rejectedOtherStore++
                continue
            }

            val priceEur = DealFilter.extractPriceEur(visible)
                ?: DealFilter.extractPriceEur(combined)
                ?: findInCardAncestors(el) { DealFilter.extractPriceEur(it) }
                ?: continue

            val dates = DealFilter.extractDates(visible)
                ?: DealFilter.extractDates(combined)
                ?: findInCardAncestors(el) { DealFilter.extractDates(it) }
                ?: continue

            val (validFrom, validTo) = dates
            if (!DealFilter.isCurrentlyValid(validFrom, validTo, requireValidFrom)) continue

            counters.targetStoreCurrent++

            val (textVolVisible, isTargetVisible) = DealFilter.detectAnyVolume(visible)
            val (textVolume, textIsTargetVolume) = if (textVolVisible != null) {
                Pair(textVolVisible, isTargetVisible)
            } else {
                DealFilter.detectAnyVolume(combined)
            }

            val dealUrl = findBestLink(el, finalUrl)
            val imageUrl = extractProductImageUrl(el, finalUrl)
            val cleanName = cleanProductTitle(visible, store)

            candidates.add(
                CandidateDeal(
                    store = store,
                    brand = brand,
                    productName = DealFilter.truncateChars(cleanName, 100),
                    textVolume = textVolume,
                    textIsTargetVolume = textIsTargetVolume,
                    priceEur = priceEur,
                    validFrom = validFrom,
                    validTo = validTo,
                    sourceId = source.id,
                    sourceName = source.name,
                    sourceUrl = dealUrl,
                    pageUrl = finalUrl,
                    imageUrl = imageUrl,
                    parseStrategy = if (customSelector != null) "html-custom" else "html-auto",
                ),
            )
        }

        if (candidates.size > htmlBefore) {
            strategies.add(if (customSelector != null) "html-custom" else "html-auto")
        }

        return ParseOutput(
            candidates = candidates,
            stats = counters.toImmutable(),
            strategyUsed = if (strategies.isEmpty()) "none" else strategies.joinToString("+"),
            antiBotDetected = antiBot,
            pageTitle = pageTitle,
            storeFilterUrls = storeFilterUrls,
            paginationUrls = paginationUrls,
            discoveredLinks = discoveredLinks,
        )
    }

    private fun cleanProductTitle(visible: String, storeName: String): String {
        var s = visible.replace("Zobraziť leták", "").trim()
        if (s.startsWith(storeName, ignoreCase = true)) {
            s = s.substring(storeName.length).trim()
        }
        return DealFilter.collapseWs(s)
    }

    private fun pickBestFromSrcset(srcset: String): String? {
        var bestWeight = -1
        var bestUrl: String? = null
        for (part in srcset.split(",")) {
            val tokens = part.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val url = tokens[0]
            val weight = tokens.getOrNull(1)
                ?.trimEnd('w', 'x')
                ?.toIntOrNull()
                ?: 1
            if (weight >= bestWeight) {
                bestWeight = weight
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun extractProductImageUrl(el: Element, baseUrl: String): String? {
        findBestImgInSubtree(el, baseUrl)?.let { return it }

        val parent = el.parent()
        if (parent != null) {
            val ptxt = DealFilter.collapseWs(parent.text())
            if (ptxt.length <= 1000 && ptxt.count { it == '€' } <= 3) {
                return findBestImgInSubtree(parent, baseUrl)
            }
        }
        return null
    }

    private fun findBestImgInSubtree(root: Element, baseUrl: String): String? {
        val scored = mutableListOf<Pair<Int, String>>()

        for (img in root.select("img")) {
            val rawUrl = img.attr("data-src").trim().ifEmpty { null }
                ?: img.attr("data-lazy-src").trim().ifEmpty { null }
                ?: img.attr("data-original").trim().ifEmpty { null }
                ?: img.attr("srcset").trim().ifEmpty { null }?.let { pickBestFromSrcset(it) }
                ?: img.attr("src").trim().ifEmpty { null }
                ?: continue

            val resolved = DealFilter.resolveUrl(baseUrl, rawUrl)
            if (resolved.isEmpty()) continue

            val lowerU = resolved.lowercase()
            if (lowerU.endsWith(".svg") || lowerU.contains(".svg?")) continue

            val alt = img.attr("alt").lowercase()
            val cls = img.className().lowercase()
            val meta = "$lowerU $alt $cls"

            if (meta.contains("logo") ||
                meta.contains("icon") ||
                meta.contains("predajca") ||
                meta.contains("retailer") ||
                meta.contains("shop-img") ||
                meta.contains("avatar") ||
                meta.contains("placeholder")
            ) {
                continue
            }

            var score = 10
            if (meta.contains("product") ||
                meta.contains("produkt") ||
                meta.contains("letak") ||
                meta.contains("offer") ||
                meta.contains("akci") ||
                meta.contains("upload") ||
                meta.contains("media")
            ) {
                score += 10
            }
            if (alt.contains("coca") || alt.contains("pepsi")) score += 15
            if (lowerU.contains(".webp") || lowerU.contains(".jpg") || lowerU.contains(".jpeg") || lowerU.contains(".png")) {
                score += 5
            }

            scored.add(Pair(score, resolved))
        }

        for (src in root.select("picture source[srcset]")) {
            val raw = pickBestFromSrcset(src.attr("srcset")) ?: continue
            val resolved = DealFilter.resolveUrl(baseUrl, raw)
            val lowerU = resolved.lowercase()
            if (resolved.isNotEmpty() && !lowerU.contains("logo") && !lowerU.endsWith(".svg")) {
                scored.add(Pair(12, resolved))
            }
        }

        return scored.maxByOrNull { it.first }?.second
    }

    private fun discoverLinks(
        document: Document,
        finalUrl: String,
        rootUrl: String,
        discoverStoreFilters: Boolean,
    ): Triple<List<Pair<String, String>>, List<String>, List<String>> {
        val baseHost = DealFilter.urlHost(finalUrl)
        val rootPath = DealFilter.urlPath(rootUrl).lowercase()
        val curPath = DealFilter.urlPath(finalUrl).lowercase()
        val productSlug = DealFilter.urlSlug(rootUrl).orEmpty()

        val storeFilters = mutableListOf<Pair<String, String>>()
        val pagination = mutableListOf<String>()
        val diag = mutableListOf<String>()
        val seenUrls = HashSet<String>().apply { add(finalUrl) }

        for (a in document.select("a[href]")) {
            val href = a.attr("href")
            val resolved = DealFilter.resolveUrl(finalUrl, href)
            if (resolved.isEmpty() || DealFilter.urlHost(resolved) != baseHost) continue

            val linkText = DealFilter.collapseWs(a.text())
            val lowerText = linkText.lowercase()
            val resolvedLower = resolved.lowercase()
            val resolvedPath = DealFilter.urlPath(resolved).lowercase()
            val rel = a.attr("rel").lowercase()
            val aria = a.attr("aria-label").lowercase()

            if (discoverStoreFilters && linkText.isNotEmpty() && linkText.length <= 35) {
                val strippedText = linkText.trimEnd { it.isDigit() || it == '(' || it == ')' || it == ' ' }.trim()
                val matchedStore = DealFilter.detectTargetStore(strippedText, ALLOWED_STORES)
                if (matchedStore != null) {
                    val scopedToProduct = (productSlug.isNotEmpty() && resolvedLower.contains(productSlug)) ||
                        (resolvedPath == rootPath && resolved.contains("?"))
                    if (scopedToProduct && seenUrls.add(resolved)) {
                        diag.add("[predajca:$matchedStore] $resolved")
                        storeFilters.add(Pair(resolved, matchedStore))
                        continue
                    }
                }
            }

            val pageNum = lowerText.toIntOrNull()
            val isPageNum = pageNum != null && pageNum in 2..25
            val isNextLabel = rel.contains("next") ||
                lowerText == ">" ||
                lowerText == "»" ||
                lowerText == "›" ||
                lowerText == "→" ||
                lowerText.contains("ďalš") ||
                lowerText.contains("dals") ||
                lowerText.contains("nasleduj") ||
                lowerText.contains("načítať") ||
                lowerText.contains("nacitat") ||
                lowerText.contains("zobraziť viac") ||
                lowerText == "next" ||
                aria.contains("next") ||
                aria.contains("ďalš") ||
                aria.contains("dals")

            val hasPageQuery = resolvedLower.contains("page=") ||
                resolvedLower.contains("strana=") ||
                resolvedLower.contains("?p=") ||
                resolvedLower.contains("&p=") ||
                resolvedLower.contains("offset=") ||
                resolvedLower.contains("pg=")

            val sameScope = resolvedPath == curPath ||
                resolvedPath == rootPath ||
                resolvedPath.startsWith("$curPath/") ||
                resolvedPath.startsWith("$rootPath/") ||
                (productSlug.isNotEmpty() && resolvedLower.contains(productSlug))

            if (sameScope && (isNextLabel || isPageNum || hasPageQuery)) {
                if (seenUrls.add(resolved)) {
                    diag.add("[strana:'$linkText'] $resolved")
                    pagination.add(resolved)
                }
            }
        }

        for (el in document.select("[data-next-url], [data-url], [hx-get]")) {
            for (attr in listOf("data-next-url", "data-url", "hx-get")) {
                val valStr = el.attr(attr).trim()
                if (valStr.isEmpty()) continue
                val resolved = DealFilter.resolveUrl(finalUrl, valStr)
                if (resolved.isEmpty() || DealFilter.urlHost(resolved) != baseHost) continue
                val rl = resolved.lowercase()
                if ((rl.contains("page=") ||
                        rl.contains("strana=") ||
                        rl.contains("offset=") ||
                        (productSlug.isNotEmpty() && rl.contains(productSlug))) &&
                    seenUrls.add(resolved)
                ) {
                    diag.add("[$attr] $resolved")
                    pagination.add(resolved)
                }
            }
        }

        return Triple(storeFilters, pagination, diag)
    }

    private fun findMinimalOfferCards(document: Document): List<Element> {
        val brandAndPrice = mutableListOf<Element>()
        for (el in document.select("article, li, tr, div, section, a")) {
            val visible = DealFilter.collapseWs(el.text())
            if (visible.length < 10 || visible.length > 950) continue
            val meta = collectElementMetadata(el, visible)
            if (DealFilter.detectBrand(meta) == null) continue
            val hasPrice = visible.contains('€') || DealFilter.extractPriceEur(visible) != null
            if (hasPrice) {
                brandAndPrice.add(el)
            }
        }

        val bpSet = HashSet<Element>(brandAndPrice)
        return brandAndPrice.filter { el ->
            el.allElements.none { child -> child !== el && bpSet.contains(child) }
        }
    }

    private fun collectElementMetadata(el: Element, visible: String): String {
        val parts = mutableListOf(visible)
        for (attr in listOf("title", "aria-label", "data-store", "data-shop", "data-retailer", "href")) {
            val v = el.attr(attr).trim()
            if (v.isNotEmpty()) parts.add(v.replace(Regex("[/\\-_?]"), " "))
        }
        for (img in el.select("img")) {
            for (attr in listOf("alt", "title", "src", "data-src")) {
                val v = img.attr(attr).trim()
                if (v.isNotEmpty()) parts.add(v.replace(Regex("[/\\-_?.]"), " "))
            }
        }
        for (a in el.select("a[href], a[title], [aria-label]")) {
            for (attr in listOf("title", "aria-label", "href")) {
                val v = a.attr(attr).trim()
                if (v.isNotEmpty()) parts.add(v.replace(Regex("[/\\-_?]"), " "))
            }
        }
        return DealFilter.collapseWs(parts.joinToString(" "))
    }

    private fun <T> findInCardAncestors(el: Element, extractor: (String) -> T?): T? {
        var current = el.parent()
        var depth = 0
        while (current != null && depth < 2) {
            val txt = DealFilter.collapseWs(current.text())
            if (txt.length <= 1000 && txt.count { it == '€' } <= 4) {
                extractor(txt)?.let { return it }
            } else {
                break
            }
            current = current.parent()
            depth++
        }
        return null
    }

    private fun findBestLink(el: Element, baseUrl: String): String {
        el.attr("href").takeIf { it.isNotBlank() }?.let {
            val r = DealFilter.resolveUrl(baseUrl, it)
            if (r.isNotEmpty()) return r
        }
        el.selectFirst("a[href]")?.attr("href")?.let {
            val r = DealFilter.resolveUrl(baseUrl, it)
            if (r.isNotEmpty()) return r
        }
        el.parent()?.attr("href")?.takeIf { it.isNotBlank() }?.let {
            val r = DealFilter.resolveUrl(baseUrl, it)
            if (r.isNotEmpty()) return r
        }
        return baseUrl
    }

    private fun extractFromJsonValue(
        value: Any,
        ctxStore: String?,
        ctxFrom: LocalDate?,
        ctxTo: LocalDate?,
        source: SourceConfig,
        finalUrl: String,
        requireValidFrom: Boolean,
        strategyLabel: String,
        out: MutableList<CandidateDeal>,
        stats: MutableStats,
    ) {
        when (value) {
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    val item = value.opt(i) ?: continue
                    extractFromJsonValue(
                        item, ctxStore, ctxFrom, ctxTo, source, finalUrl,
                        requireValidFrom, strategyLabel, out, stats,
                    )
                }
            }

            is JSONObject -> {
                var localStore = ctxStore
                var localFrom = ctxFrom
                var localTo = ctxTo
                val nameParts = mutableListOf<String>()
                var price: Double? = null
                var itemUrl: String? = null
                var imageUrl: String? = null

                val keys = value.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = value.opt(k) ?: continue
                    val kl = k.lowercase()

                    when (v) {
                        is String -> {
                            when {
                                kl.contains("store") || kl.contains("shop") || kl.contains("retailer") ||
                                    kl.contains("chain") || kl.contains("obchod") || kl.contains("vendor") ||
                                    kl.contains("merchant") || kl.contains("seller") -> {
                                    if (v.isNotBlank()) localStore = v.trim()
                                }

                                kl == "name" || kl == "title" || kl == "product" || kl == "nazov" ||
                                    kl == "label" || kl == "description" || kl.contains("product_name") -> {
                                    nameParts.add(v)
                                }

                                kl == "url" || kl == "link" || kl == "href" -> {
                                    if (itemUrl == null) {
                                        val r = DealFilter.resolveUrl(finalUrl, v)
                                        if (r.isNotEmpty()) itemUrl = r
                                    }
                                }

                                kl == "image" || kl == "img" || kl.contains("image_url") || kl.contains("thumbnail") -> {
                                    if (imageUrl == null) {
                                        val r = DealFilter.resolveUrl(finalUrl, v)
                                        if (r.isNotEmpty() && !r.lowercase().endsWith(".svg")) imageUrl = r
                                    }
                                }

                                kl.contains("valid_from") || kl.contains("date_from") ||
                                    kl.contains("start_date") || kl == "from" || kl == "validfrom" -> {
                                    DealFilter.parseIsoDate(v)?.let { localFrom = it }
                                }

                                kl.contains("valid_to") || kl.contains("date_to") || kl.contains("end_date") ||
                                    kl.contains("pricevaliduntil") || kl.contains("valid_until") ||
                                    kl.contains("expires") || kl == "to" || kl == "validthrough" -> {
                                    DealFilter.parseIsoDate(v)?.let { localTo = it }
                                        ?: DealFilter.extractDates(v)?.let { localTo = it.second }
                                }

                                kl.contains("validity") || kl.contains("platnost") || kl.contains("date") -> {
                                    DealFilter.extractDates(v)?.let { (f, t) ->
                                        if (f != null) localFrom = f
                                        localTo = t
                                    }
                                }

                                (kl.contains("price") || kl.contains("cena")) && price == null -> {
                                    val p = DealFilter.extractPriceEur(v)
                                        ?: v.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.30..25.00 }
                                    if (p != null) price = Math.round(p * 100.0) / 100.0
                                }
                            }
                        }

                        is Number -> {
                            val num = v.toDouble()
                            if ((kl.contains("price") || kl.contains("cena")) &&
                                !kl.contains("old") && !kl.contains("regular") && !kl.contains("unit") &&
                                num in 0.30..25.00
                            ) {
                                val rounded = Math.round(num * 100.0) / 100.0
                                price = price?.let { minOf(it, rounded) } ?: rounded
                            }
                        }

                        is JSONObject -> {
                            if (kl == "seller" || kl == "retailer" || kl == "shop" || kl == "store") {
                                v.optString("name", "").trim().takeIf { it.isNotEmpty() }?.let { localStore = it }
                            }
                            if (kl == "offers" && price == null) {
                                val pVal = v.opt("price")
                                val parsedP = when (pVal) {
                                    is Number -> pVal.toDouble().takeIf { it in 0.30..25.00 }
                                    is String -> pVal.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.30..25.00 }
                                    else -> null
                                }
                                if (parsedP != null) price = Math.round(parsedP * 100.0) / 100.0
                                v.optString("validFrom", "").takeIf { it.isNotBlank() }?.let {
                                    DealFilter.parseIsoDate(it)?.let { d -> localFrom = d }
                                }
                                val untilStr = v.optString("priceValidUntil", "").ifBlank { v.optString("validThrough", "") }
                                if (untilStr.isNotBlank()) {
                                    DealFilter.parseIsoDate(untilStr)?.let { localTo = it }
                                }
                            }
                        }
                    }
                }

                if (nameParts.isNotEmpty() && price != null) {
                    stats.rawCandidates++
                    val joined = DealFilter.collapseWs(nameParts.joinToString(" "))
                    val brand = DealFilter.detectBrand(joined)
                    if (brand != null) {
                        stats.matchedBrand++
                        val store = DealFilter.detectStrictTargetStore(
                            visibleText = localStore ?: joined,
                            metaText = joined,
                            storeHint = localStore,
                        )
                        if (store != null) {
                            val resolvedDates = localTo?.let { Pair(localFrom, it) } ?: DealFilter.extractDates(joined)
                            if (resolvedDates != null) {
                                val (effFrom, effTo) = resolvedDates
                                if (DealFilter.isCurrentlyValid(effFrom, effTo, requireValidFrom)) {
                                    stats.targetStoreCurrent++
                                    val (textVol, isTarget) = DealFilter.detectAnyVolume(joined)
                                    out.add(
                                        CandidateDeal(
                                            store = store,
                                            brand = brand,
                                            productName = DealFilter.truncateChars(joined, 100),
                                            textVolume = textVol,
                                            textIsTargetVolume = isTarget,
                                            priceEur = price,
                                            validFrom = effFrom,
                                            validTo = effTo,
                                            sourceId = source.id,
                                            sourceName = source.name,
                                            sourceUrl = itemUrl ?: finalUrl,
                                            pageUrl = finalUrl,
                                            imageUrl = imageUrl,
                                            parseStrategy = strategyLabel,
                                        ),
                                    )
                                }
                            }
                        } else {
                            stats.rejectedOtherStore++
                        }
                    }
                }

                val subKeys = value.keys()
                while (subKeys.hasNext()) {
                    val v = value.opt(subKeys.next())
                    if (v is JSONObject || v is JSONArray) {
                        extractFromJsonValue(
                            v, localStore, localFrom, localTo, source, finalUrl,
                            requireValidFrom, strategyLabel, out, stats,
                        )
                    }
                }
            }
        }
    }

    fun dedupCandidates(candidates: List<CandidateDeal>): List<CandidateDeal> {
        val sorted = candidates.sortedWith(
            compareBy<CandidateDeal> { it.store }
                .thenBy { it.brand }
                .thenBy { it.priceEur }
                .thenBy { it.validTo }
                .thenBy { it.productName }
                .thenByDescending { it.imageUrl != null }
                .thenByDescending { it.textVolume != null },
        )
        val result = mutableListOf<CandidateDeal>()
        for (c in sorted) {
            val prev = result.lastOrNull()
            val isDup = prev != null &&
                prev.store == c.store &&
                prev.brand == c.brand &&
                prev.validTo == c.validTo &&
                abs(prev.priceEur - c.priceEur) < 0.001 &&
                prev.productName == c.productName
            if (!isDup) result.add(c)
        }
        return result
    }

    fun dedupDeals(deals: List<Deal>): List<Deal> {
        val sorted = deals.sortedWith(
            compareBy<Deal> { it.store }
                .thenBy { it.brand }
                .thenBy { it.volume }
                .thenBy { it.priceEur }
                .thenBy { it.validTo }
                .thenByDescending { it.validFrom != null },
        )
        val deduped = mutableListOf<Deal>()
        for (d in sorted) {
            val prev = deduped.lastOrNull()
            val isDup = prev != null &&
                prev.store == d.store &&
                prev.brand == d.brand &&
                prev.volume == d.volume &&
                prev.validTo == d.validTo &&
                abs(prev.priceEur - d.priceEur) < 0.001
            if (!isDup) deduped.add(d)
        }
        return deduped.sortedWith(compareBy<Deal> { it.priceEur }.thenBy { it.store })
    }

    private fun detectAntiBot(body: String): Boolean {
        val lower = body.lowercase()
        return lower.contains("cf-chl-") ||
            lower.contains("just a moment...") ||
            lower.contains("attention required! | cloudflare") ||
            lower.contains("_incapsula_resource") ||
            lower.contains("datadome") ||
            lower.contains("enable javascript and cookies to continue")
    }

    private class MutableStats {
        var rawCandidates: Int = 0
        var matchedBrand: Int = 0
        var rejectedOtherStore: Int = 0
        var targetStoreCurrent: Int = 0

        fun toImmutable() = FilterStats(
            rawCandidates = rawCandidates,
            matchedBrand = matchedBrand,
            rejectedOtherStore = rejectedOtherStore,
            targetStoreCurrent = targetStoreCurrent,
        )
    }
}
