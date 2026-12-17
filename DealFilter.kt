package sk.colaakcie.app.logic

import sk.colaakcie.app.model.ALLOWED_STORES
import java.time.LocalDate
import kotlin.math.roundToInt

object DealFilter {

    private val TARGET_STORE_RE = Regex(
        "(?:^|[^a-z0-9])(billa|kaufland|tesco|lidl|biedronka)(?:sk)?(?:[^a-z0-9]|\$)",
        RegexOption.IGNORE_CASE,
    )

    private val PREFIX_BEFORE_DATE_RE = Regex(
        "^\\s*([A-Za-zÁÄČĎÉÍĹĽŇÓÔŔŠŤÚÝŽáäčďéíĺľňóôŕšťúýž0-9][A-Za-zÁÄČĎÉÍĹĽŇÓÔŔŠŤÚÝŽáäčďéíĺľňóôŕšťúýž0-9\\-.\\s]{1,28}?)\\s+\\d{1,2}\\.\\s*\\d{1,2}\\.",
    )

    private val OTHER_STORE_RE = Regex(
        "(?:^|[^a-z0-9])(COOP\\s+Jednota|Jednota|Metro|KON-?RAD|FRESH|Klas|Terno|Kraj|Milk-?Agro|CBA|Koruna|101\\s+Drogerie|Teta|Laba[sš]|Tempo|Môj\\s+obchod|Sint[rř]a|GVP|Libex|Action|Pepco|Tedi|Alza|Nay|Planeo|DM\\s+drogerie)(?:[^a-z0-9]|\$)",
        RegexOption.IGNORE_CASE,
    )

    private val VOLUME_TARGET_L_RE = Regex(
        "(?:^|[^\\d,.])(1[,.]50?|2(?:[,.]00?)?)\\s*l(?:it(?:er|re|ra|rov|\\.)?)?(?:[^a-záäčďéíĺľňóôŕšťúýž]|\$)",
        RegexOption.IGNORE_CASE,
    )

    private val VOLUME_TARGET_ML_RE = Regex(
        "(?:^|[^\\d])(1500|2000)\\s*ml(?:[^a-záäčďéíĺľňóôŕšťúýž]|\$)",
        RegexOption.IGNORE_CASE,
    )

    private val VOLUME_TARGET_OCR_RE = Regex(
        "(?:^|[^\\d,.])(1[,.]50?|2[,.]00?)\\s*[lLI|](?:[^a-zA-Záäčďéíĺľňóôŕšťúýž€]|\$)",
    )

    private val VOLUME_ANY_L_RE = Regex(
        "(?:^|[^\\d,.])(\\d(?:[,.]\\d{1,2})?)\\s*l(?:it(?:er|re|ra|rov|\\.)?)?(?:[^a-záäčďéíĺľňóôŕšťúýž]|\$)",
        RegexOption.IGNORE_CASE,
    )

    private val VOLUME_ANY_ML_RE = Regex(
        "(?:^|[^\\d])(\\d{3,4})\\s*ml(?:[^a-záäčďéíĺľňóôŕšťúýž]|\$)",
        RegexOption.IGNORE_CASE,
    )

    private val PRICE_EUR_AFTER_RE = Regex(
        "(?:^|[^\\d,.])(\\d{1,2})\\s*[,.]\\s*(\\d{2})\\s*€",
    )

    private val PRICE_EUR_BEFORE_RE = Regex(
        "€\\s*(\\d{1,2})\\s*[,.]\\s*(\\d{2})(?:[^\\d,.]|\$)",
    )

    private val PRICE_EUR_SPLIT_RE = Regex(
        "(?:^|[^\\d,.])(\\d{1,2})\\s+(\\d{2})\\s*€",
    )

    private val PRICE_FALLBACK_RE = Regex(
        "(?:^|[^\\d,.])(\\d{1,2}),(\\d{2})(?:[^\\d,.]|\$)",
    )

    private val DATE_RANGE_RE = Regex(
        "(?:od\\s*)?(?:(?:po|ut|st|št|pi|so|ne|pon|uto|str|štv|pia|sob|ned)\\.?\\s+)?(\\d{1,2})\\.\\s*(\\d{1,2})\\.(?:\\s*(\\d{4}))?\\s*(?:-|–|—|\\bdo\\b)\\s*(?:(?:po|ut|st|št|pi|so|ne|pon|uto|str|štv|pia|sob|ned)\\.?\\s+)?(\\d{1,2})\\.\\s*(\\d{1,2})\\.(?:\\s*(\\d{4}))?",
        RegexOption.IGNORE_CASE,
    )

    private val DATE_UNTIL_RE = Regex(
        "(?:plat[ií]\\s+)?(?:do|kon[cč][ií])\\s+(?:(?:po|ut|st|št|pi|so|ne|pon|uto|str|štv|pia|sob|ned)\\.?\\s+)?(\\d{1,2})\\.\\s*(\\d{1,2})\\.(?:\\s*(\\d{4}))?",
        RegexOption.IGNORE_CASE,
    )

    private val DATE_DAYS_LEFT_RE = Regex(
        "(?:e[sš]te|ost[aá]va(?:j[uú])?)\\s+(\\d{1,2})\\s*(?:de[nň]|dni|dn[ií])",
        RegexOption.IGNORE_CASE,
    )

    private val DATE_ISO_RE = Regex("(\\d{4})-(\\d{2})-(\\d{2})")

    fun detectBrand(text: String): String? {
        val lower = text.lowercase()
        return when {
            lower.contains("coca-cola") || lower.contains("coca cola") || lower.contains("cocacola") -> "Coca-Cola"
            lower.contains("pepsi") -> "Pepsi"
            else -> null
        }
    }

    fun detectTargetStore(text: String, allowedStores: List<String> = ALLOWED_STORES): String? {
        for (match in TARGET_STORE_RE.findAll(text)) {
            val raw = match.groupValues[1].lowercase()
            val canonical = when (raw) {
                "billa" -> "Billa"
                "kaufland" -> "Kaufland"
                "tesco" -> "Tesco"
                "lidl" -> "Lidl"
                "biedronka" -> "Biedronka"
                else -> continue
            }
            if (allowedStores.any { it.equals(canonical, ignoreCase = true) }) {
                return canonical
            }
        }
        return null
    }

    fun detectStrictTargetStore(
        visibleText: String,
        metaText: String,
        storeHint: String?,
        allowedStores: List<String> = ALLOWED_STORES,
    ): String? {
        val prefixMatch = PREFIX_BEFORE_DATE_RE.find(visibleText)
        if (prefixMatch != null) {
            val prefix = prefixMatch.groupValues[1].trim()
            val lower = prefix.lowercase()
            val isDateWord = lower == "od" || lower == "platí" || lower == "plati" || lower == "akcia"
            if (prefix.isNotEmpty() && !isDateWord) {
                return detectTargetStore(prefix, allowedStores)
            }
        }

        if (OTHER_STORE_RE.containsMatchIn(visibleText)) {
            return null
        }

        detectTargetStore(visibleText, allowedStores)?.let { return it }
        detectTargetStore(metaText, allowedStores)?.let { return it }

        if (!storeHint.isNullOrBlank()) {
            return detectTargetStore(storeHint, allowedStores)
        }
        return null
    }

    fun detectTargetVolume(text: String): String? {
        val mL = VOLUME_TARGET_L_RE.find(text)
        if (mL != null) {
            val raw = mL.groupValues[1].replace(',', '.')
            if (raw.startsWith("1.5")) return "1,5 l"
            if (raw.startsWith("2")) return "2 l"
        }

        val mMl = VOLUME_TARGET_ML_RE.find(text)
        if (mMl != null) {
            return when (mMl.groupValues[1]) {
                "1500" -> "1,5 l"
                "2000" -> "2 l"
                else -> null
            }
        }
        return null
    }

    fun detectTargetVolumeOcr(text: String): String? {
        detectTargetVolume(text)?.let { return it }

        val mOcr = VOLUME_TARGET_OCR_RE.find(text)
        if (mOcr != null) {
            val raw = mOcr.groupValues[1].replace(',', '.')
            if (raw.startsWith("1.5")) return "1,5 l"
            if (raw.startsWith("2")) return "2 l"
        }
        return null
    }

    fun detectAnyVolume(text: String): Pair<String?, Boolean> {
        detectTargetVolume(text)?.let { return Pair(it, true) }

        val mL = VOLUME_ANY_L_RE.find(text)
        if (mL != null) {
            val normalized = mL.groupValues[1].replace('.', ',')
            return Pair("$normalized l", false)
        }

        val mMl = VOLUME_ANY_ML_RE.find(text)
        if (mMl != null) {
            return Pair("${mMl.groupValues[1]} ml", false)
        }

        return Pair(null, false)
    }

    private fun isUnitOrDiscountPrice(text: String, start: Int, endExclusive: Int): Boolean {
        val safeEnd = endExclusive.coerceAtMost(text.length)
        val after = text.substring(safeEnd).trimStart().lowercase()
        if (after.startsWith("/l") ||
            after.startsWith("/ l") ||
            after.startsWith("/1l") ||
            after.startsWith("/1 l") ||
            after.startsWith("za 1") ||
            after.startsWith("na 1") ||
            after.startsWith("za liter")
        ) {
            return true
        }

        val safeStart = start.coerceAtLeast(0)
        val before = text.substring(0, safeStart).trimEnd().lowercase()
        if (before.endsWith("-") ||
            before.endsWith("−") ||
            before.endsWith("zľava") ||
            before.endsWith("zlava") ||
            before.endsWith("ušetríte") ||
            before.endsWith("usetrite") ||
            before.endsWith("ušetrite")
        ) {
            return true
        }

        return false
    }

    private fun parseValidPrice(eurosStr: String, centsStr: String): Double? {
        val euros = eurosStr.toDoubleOrNull() ?: return null
        val cents = centsStr.toDoubleOrNull() ?: return null
        val price = euros + cents / 100.0
        return if (price in 0.30..25.00) {
            (price * 100.0).roundToInt() / 100.0
        } else {
            null
        }
    }

    fun extractPriceEur(text: String): Double? {
        val candidates = mutableListOf<Double>()

        for (m in PRICE_EUR_AFTER_RE.findAll(text)) {
            val g1 = m.groups[1] ?: continue
            if (isUnitOrDiscountPrice(text, g1.range.first, m.range.last + 1)) continue
            parseValidPrice(m.groupValues[1], m.groupValues[2])?.let { candidates.add(it) }
        }
        if (candidates.isNotEmpty()) return candidates.minOrNull()

        for (m in PRICE_EUR_BEFORE_RE.findAll(text)) {
            val g2 = m.groups[2] ?: continue
            if (isUnitOrDiscountPrice(text, m.range.first, g2.range.last + 1)) continue
            parseValidPrice(m.groupValues[1], m.groupValues[2])?.let { candidates.add(it) }
        }
        if (candidates.isNotEmpty()) return candidates.minOrNull()

        for (m in PRICE_EUR_SPLIT_RE.findAll(text)) {
            val g1 = m.groups[1] ?: continue
            if (isUnitOrDiscountPrice(text, g1.range.first, m.range.last + 1)) continue
            parseValidPrice(m.groupValues[1], m.groupValues[2])?.let { candidates.add(it) }
        }
        if (candidates.isNotEmpty()) return candidates.minOrNull()

        for (m in PRICE_FALLBACK_RE.findAll(text)) {
            val g1 = m.groups[1] ?: continue
            val g2 = m.groups[2] ?: continue
            if (isUnitOrDiscountPrice(text, g1.range.first, g2.range.last + 1)) continue
            parseValidPrice(m.groupValues[1], m.groupValues[2])?.let { candidates.add(it) }
        }
        return candidates.minOrNull()
    }

    fun extractDates(text: String, today: LocalDate = LocalDate.now()): Pair<LocalDate?, LocalDate>? {
        val currentYear = today.year

        for (m in DATE_RANGE_RE.findAll(text)) {
            val d1 = m.groupValues[1].toIntOrNull() ?: continue
            val m1 = m.groupValues[2].toIntOrNull() ?: continue
            val explicitY1 = m.groupValues[3].toIntOrNull()
            val d2 = m.groupValues[4].toIntOrNull() ?: continue
            val m2 = m.groupValues[5].toIntOrNull() ?: continue
            val explicitY2 = m.groupValues[6].toIntOrNull()

            var y1 = explicitY1 ?: currentYear
            var y2 = explicitY2 ?: y1

            if (explicitY1 == null && explicitY2 == null && m2 < m1) {
                if (today.monthValue <= 2 && m1 >= 11) {
                    y1 = currentYear - 1
                    y2 = currentYear
                } else {
                    y2 = y1 + 1
                }
            } else if (explicitY2 == null && m2 < m1) {
                y2 = y1 + 1
            }

            val from = runCatching { LocalDate.of(y1, m1, d1) }.getOrNull() ?: continue
            val to = runCatching { LocalDate.of(y2, m2, d2) }.getOrNull() ?: continue
            if (!from.isAfter(to)) {
                return Pair(from, to)
            }
        }

        for (m in DATE_UNTIL_RE.findAll(text)) {
            val d = m.groupValues[1].toIntOrNull() ?: continue
            val mo = m.groupValues[2].toIntOrNull() ?: continue
            val explicitY = m.groupValues[3].toIntOrNull()
            var y = explicitY ?: currentYear
            if (explicitY == null && today.monthValue >= 11 && mo <= 2) {
                y += 1
            }
            val to = runCatching { LocalDate.of(y, mo, d) }.getOrNull() ?: continue
            return Pair(null, to)
        }

        val daysMatch = DATE_DAYS_LEFT_RE.find(text)
        if (daysMatch != null) {
            val days = daysMatch.groupValues[1].toLongOrNull()
            if (days != null && days in 1L..60L) {
                return Pair(null, today.plusDays(days))
            }
        }

        val lower = text.lowercase()
        if (lower.contains("končí dnes") ||
            lower.contains("konci dnes") ||
            lower.contains("dnes končí") ||
            lower.contains("dnes konci") ||
            lower.contains("posledný deň") ||
            lower.contains("posledny den")
        ) {
            return Pair(null, today)
        }
        if (lower.contains("končí zajtra") ||
            lower.contains("konci zajtra") ||
            lower.contains("do zajtra")
        ) {
            return Pair(null, today.plusDays(1))
        }

        return null
    }

    fun parseIsoDate(text: String): LocalDate? {
        val m = DATE_ISO_RE.find(text) ?: return null
        val y = m.groupValues[1].toIntOrNull() ?: return null
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        val d = m.groupValues[3].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(y, mo, d) }.getOrNull()
    }

    fun isCurrentlyValid(
        validFrom: LocalDate?,
        validTo: LocalDate,
        requireValidFrom: Boolean,
        today: LocalDate = LocalDate.now(),
    ): Boolean {
        if (requireValidFrom && validFrom == null) return false
        if (validFrom != null && today.isBefore(validFrom)) return false
        return !today.isAfter(validTo)
    }

    fun resolveUrl(baseUrl: String, href: String): String {
        val h = href.trim()
        if (h.isEmpty() ||
            h.startsWith("#") ||
            h.lowercase().startsWith("javascript:") ||
            h.lowercase().startsWith("data:")
        ) {
            return ""
        }
        val cleanH = h.substringBefore("#").trim()
        if (cleanH.isEmpty()) return ""
        if (cleanH.startsWith("http://") || cleanH.startsWith("https://")) return cleanH

        val schemeEnd = baseUrl.indexOf("://")
        if (schemeEnd < 0) return ""
        val scheme = baseUrl.substring(0, schemeEnd)
        val afterScheme = baseUrl.substring(schemeEnd + 3)
        val host = afterScheme.substringBefore("/").substringBefore("?")

        return when {
            cleanH.startsWith("//") -> "$scheme:$cleanH"
            cleanH.startsWith("/") -> "$scheme://$host$cleanH"
            cleanH.startsWith("?") -> "${baseUrl.substringBefore("?")}$cleanH"
            else -> {
                val baseNoQ = baseUrl.substringBefore("?")
                val lastSlash = baseNoQ.lastIndexOf("/")
                val dir = if (lastSlash > schemeEnd + 2) baseNoQ.substring(0, lastSlash + 1) else "$baseNoQ/"
                "$dir$cleanH"
            }
        }
    }

    fun urlHost(url: String): String? {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return null
        return url.substring(schemeEnd + 3)
            .substringBefore("/")
            .substringBefore("?")
            .lowercase()
    }

    fun urlPath(url: String): String {
        val noQ = url.substringBefore("?")
        val schemeEnd = noQ.indexOf("://")
        if (schemeEnd < 0) return noQ
        val after = noQ.substring(schemeEnd + 3)
        val slash = after.indexOf("/")
        return if (slash >= 0) after.substring(slash).trimEnd('/').ifEmpty { "/" } else "/"
    }

    fun urlSlug(url: String): String? {
        return urlPath(url)
            .split("/")
            .lastOrNull { it.isNotEmpty() }
            ?.lowercase()
    }

    fun collapseWs(s: String): String = s.trim().replace(Regex("\\s+"), " ")

    fun truncateChars(s: String, maxChars: Int): String {
        return if (s.length <= maxChars) s else s.take(maxChars) + "…"
    }
}
