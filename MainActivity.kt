package sk.colaakcie.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import sk.colaakcie.app.model.AppConfig
import sk.colaakcie.app.model.Deal
import sk.colaakcie.app.model.SourceConfig
import sk.colaakcie.app.model.SourceStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val BgColor = Color(0xFF0F172A)
private val SurfaceColor = Color(0xFF1E293B)
private val SurfaceDark = Color(0xFF0B1220)
private val BorderColor = Color(0xFF334155)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)
private val CocaRed = Color(0xFFEF4444)
private val PepsiBlue = Color(0xFF3B82F6)
private val OkGreen = Color(0xFF22C55E)
private val WarnAmber = Color(0xFFF59E0B)
private val AccentBlue = Color(0xFF2563EB)

private val DateFmtSk = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val DateTimeFmtSk = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgColor,
                    surface = SurfaceColor,
                    primary = AccentBlue,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary,
                ),
            ) {
                ColaAkcieScreen()
            }
        }
    }
}

@Composable
fun ColaAkcieScreen(vm: MainViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current

    val allDeals = state.snapshot.deals
    val filteredDeals = remember(allDeals, state.selectedBrand, state.selectedVolume) {
        allDeals.filter { d ->
            (state.selectedBrand == "ALL" || d.brand == state.selectedBrand) &&
                (state.selectedVolume == "ALL" || d.volume == state.selectedVolume)
        }
    }

    val brandScoped = remember(allDeals, state.selectedBrand) {
        allDeals.filter { state.selectedBrand == "ALL" || it.brand == state.selectedBrand }
    }
    val volScoped = remember(allDeals, state.selectedVolume) {
        allDeals.filter { state.selectedVolume == "ALL" || it.volume == state.selectedVolume }
    }

    Scaffold(
        containerColor = BgColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                HeaderSection(
                    isLoading = state.isLoading,
                    onOpenSettings = { vm.setSettingsOpen(true) },
                    onRefresh = { vm.refresh() },
                )
            }

            item {
                FeedbackPanel(
                    state = state,
                    onToggleDiag = { vm.toggleDiagnostic(it) },
                )
            }

            item {
                FilterSection(
                    selectedBrand = state.selectedBrand,
                    selectedVolume = state.selectedVolume,
                    countAllBrand = volScoped.size,
                    countCoca = volScoped.count { it.brand == "Coca-Cola" },
                    countPepsi = volScoped.count { it.brand == "Pepsi" },
                    countAllVol = brandScoped.size,
                    count15 = brandScoped.count { it.volume == "1,5 l" },
                    count20 = brandScoped.count { it.volume == "2 l" },
                    onSelectBrand = { vm.setBrandFilter(it) },
                    onSelectVolume = { vm.setVolumeFilter(it) },
                )
            }

            if (filteredDeals.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceColor,
                        border = BorderStroke(1.dp, BorderColor),
                    ) {
                        Text(
                            text = if (state.isLoading) {
                                "Sťahujem ponuky z Kompas zliav a analyzujem obrázky cez ML Kit OCR..."
                            } else {
                                "Žiadne aktuálne akcie pre zvolenú značku a balenie (1,5 l / 2 l) v obchodoch Billa, Kaufland, Tesco, Lidl, Biedronka."
                            },
                            color = TextMuted,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            } else {
                items(
                    items = filteredDeals,
                    key = { "${it.store}|${it.brand}|${it.volume}|${it.priceEur}|${it.validTo}" },
                ) { deal ->
                    DealCard(
                        deal = deal,
                        onOpenFlyer = { url ->
                            if (url.startsWith("http://") || url.startsWith("https://")) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (state.settingsOpen) {
        SettingsDialog(
            initialConfig = state.config,
            onDismiss = { vm.setSettingsOpen(false) },
            onSave = { vm.saveConfigAndRefresh(it) },
        )
    }
}

@Composable
private fun HeaderSection(
    isLoading: Boolean,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Cola Akcie SK",
                    color = TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "Coca-Cola & Pepsi • 1,5 l & 2 l • 5 obchodov",
                    color = TextMuted,
                    fontSize = 12.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Nastavenia",
                        tint = TextPrimary,
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Button(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentBlue,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("OCR...", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Aktualizovať",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Aktualizovať", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = BorderColor)
    }
}

@Composable
private fun FeedbackPanel(
    state: MainUiState,
    onToggleDiag: (String) -> Unit,
) {
    val snapshot = state.snapshot
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = SurfaceColor,
        border = BorderStroke(1.dp, BorderColor),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = state.errorBanner
                        ?: if (state.isLoading) "Sťahujem dáta a spúšťam OCR..."
                        else "Nájdených akcií (1,5 l / 2 l): ${snapshot.deals.size}",
                    color = if (state.errorBanner != null) WarnAmber else TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = snapshot.updatedAt?.format(DateTimeFmtSk) ?: "-",
                    color = TextMuted,
                    fontSize = 11.sp,
                )
            }

            // OCR status box
            val ocrOk = snapshot.ocr.enabled && snapshot.ocr.available
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceDark)
                    .border(1.dp, BorderColor, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (ocrOk) OkGreen else WarnAmber),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "OCR: ${snapshot.ocr.message}",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }

            for (st in snapshot.statuses) {
                SourceStatusRow(
                    status = st,
                    expanded = state.expandedDiagnostics.contains(st.id),
                    onToggle = { onToggleDiag(st.id) },
                )
            }
        }
    }
}

@Composable
private fun SourceStatusRow(
    status: SourceStatus,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() },
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (status.ok) OkGreen else WarnAmber),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${status.name}: ${status.message}",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = "Diagnostika",
                tint = Color(0xFF93C5FD),
                modifier = Modifier.size(20.dp),
            )
        }

        if (expanded) {
            val diagText = buildString {
                appendLine("URL: ${status.url}")
                appendLine("HTTP: ${status.httpStatus ?: "-"} | Stránok: ${status.stats.pagesFetched} | Veľkosť: ${status.bodyBytes} B")
                appendLine(
                    "Štatistiky: suroví=${status.stats.rawCandidates}, značka=${status.stats.matchedBrand}, " +
                        "vyradené iné obchody=${status.stats.rejectedOtherStore}, 5 obchodov=${status.stats.targetStoreCurrent}, " +
                        "OCR skenované=${status.stats.ocrChecked}, OCR doplnené=${status.stats.ocrRescuedVolume}, " +
                        "iný objem=${status.stats.rejectedNonTargetVolume}, neznámy=${status.stats.rejectedUnknownVolume}, " +
                        "finálne=${status.stats.matchedFinal}",
                )
                if (status.fetchedUrls.isNotEmpty()) {
                    appendLine("Stiahnuté stránky (${status.fetchedUrls.size}):")
                    status.fetchedUrls.forEachIndexed { idx, u -> appendLine("  ${idx + 1}. $u") }
                }
                if (status.sampleCards.isNotEmpty()) {
                    appendLine("Kandidáti z 5 obchodov (text + OCR):")
                    status.sampleCards.forEachIndexed { idx, c -> appendLine("  ${idx + 1}. $c") }
                }
            }.trimEnd()

            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceDark)
                    .border(1.dp, BorderColor, RoundedCornerShape(6.dp))
                    .padding(8.dp),
            ) {
                Text(
                    text = diagText,
                    color = Color(0xFFCBD5E1),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
        }
    }
}

@Composable
private fun FilterSection(
    selectedBrand: String,
    selectedVolume: String,
    countAllBrand: Int,
    countCoca: Int,
    countPepsi: Int,
    countAllVol: Int,
    count15: Int,
    count20: Int,
    onSelectBrand: (String) -> Unit,
    onSelectVolume: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "ZNAČKA:",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            ChipButton("Všetko ($countAllBrand)", selectedBrand == "ALL") { onSelectBrand("ALL") }
            ChipButton("Coca-Cola ($countCoca)", selectedBrand == "Coca-Cola") { onSelectBrand("Coca-Cola") }
            ChipButton("Pepsi ($countPepsi)", selectedBrand == "Pepsi") { onSelectBrand("Pepsi") }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "BALENIE:",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            ChipButton("1,5 l + 2 l ($countAllVol)", selectedVolume == "ALL") { onSelectVolume("ALL") }
            ChipButton("1,5 l ($count15)", selectedVolume == "1,5 l") { onSelectVolume("1,5 l") }
            ChipButton("2 l ($count20)", selectedVolume == "2 l") { onSelectVolume("2 l") }
        }
    }
}

@Composable
private fun ChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(999.dp),
        color = if (selected) TextPrimary else SurfaceColor,
        border = BorderStroke(1.dp, if (selected) TextPrimary else BorderColor),
    ) {
        Text(
            text = label,
            color = if (selected) BgColor else TextPrimary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        )
    }
}

private data class StoreStyle(
    val bg: Color,
    val fg: Color,
    val accentBottom: Color? = null,
)

private fun storeStyle(store: String): StoreStyle = when (store.lowercase()) {
    "kaufland" -> StoreStyle(Color(0xFFDC2626), Color.White)
    "lidl" -> StoreStyle(Color(0xFF1D4ED8), Color(0xFFFACC15), Color(0xFFFACC15))
    "tesco" -> StoreStyle(Color(0xFF00539F), Color.White, Color(0xFFEF4444))
    "billa" -> StoreStyle(Color(0xFFFACC15), Color(0xFF111827))
    "biedronka" -> StoreStyle(Color(0xFFEAB308), Color(0xFF111827), Color(0xFFDC2626))
    else -> StoreStyle(Color(0xFF334155), TextPrimary)
}

@Composable
private fun DealCard(
    deal: Deal,
    onOpenFlyer: (String) -> Unit,
) {
    val style = storeStyle(deal.store)
    val priceText = String.format(Locale.forLanguageTag("sk-SK"), "%.2f €", deal.priceEur)
    val validityText = formatValidity(deal.validFrom, deal.validTo)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceColor,
        border = BorderStroke(1.dp, BorderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Výrazná farebná hlavička s názvom obchodu
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(style.bg),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = deal.store.uppercase(Locale.forLanguageTag("sk-SK")),
                        color = style.fg,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp,
                    )
                    Text(
                        text = deal.volume,
                        color = style.fg,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                if (style.accentBottom != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(style.accentBottom),
                    )
                }
            }

            // Obsah karty
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (deal.brand == "Coca-Cola") CocaRed else PepsiBlue,
                    ) {
                        Text(
                            text = deal.brand,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = SurfaceDark,
                        border = BorderStroke(1.dp, BorderColor),
                    ) {
                        Text(
                            text = deal.volume,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }

                    if (deal.volumeSource.contains("OCR")) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = OkGreen.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, OkGreen.copy(alpha = 0.45f)),
                        ) {
                            Text(
                                text = deal.volumeSource,
                                color = Color(0xFF86EFAC),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = priceText,
                        color = TextPrimary,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "/ ${deal.volume}",
                        color = TextMuted,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }

                Text(
                    text = deal.productName,
                    color = Color(0xFFCBD5E1),
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                HorizontalDivider(color = BorderColor)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = validityText,
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    TextButton(
                        onClick = { onOpenFlyer(deal.sourceUrl) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "Leták →",
                            color = Color(0xFF60A5FA),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

private fun formatValidity(validFrom: LocalDate?, validTo: LocalDate): String {
    return if (validFrom != null) {
        "Platí: ${validFrom.format(DateFmtSk)} – ${validTo.format(DateFmtSk)}"
    } else {
        "Platí do: ${validTo.format(DateFmtSk)}"
    }
}

@Composable
private fun SettingsDialog(
    initialConfig: AppConfig,
    onDismiss: () -> Unit,
    onSave: (AppConfig) -> Unit,
) {
    val editableSources = remember(initialConfig) {
        mutableStateListOf<SourceConfig>().apply { addAll(initialConfig.sources) }
    }
    var maxPagesText by remember(initialConfig) { mutableStateOf(initialConfig.maxPagesPerSource.toString()) }
    var ocrEnabled by remember(initialConfig) { mutableStateOf(initialConfig.ocrEnabled) }
    var requireValidFrom by remember(initialConfig) { mutableStateOf(initialConfig.requireValidFrom) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceColor,
        title = {
            Text("Nastavenia zdrojov a OCR", color = TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Povolených 5 obchodov (Billa, Kaufland, Tesco, Lidl, Biedronka) aj objemy (1,5 l / 2 l) sú pevne vynútené.",
                    color = TextMuted,
                    fontSize = 12.sp,
                )

                editableSources.forEachIndexed { idx, src ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = SurfaceDark,
                        border = BorderStroke(1.dp, BorderColor),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Zdroj #${idx + 1}", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                IconButton(
                                    onClick = { if (editableSources.size > 1) editableSources.removeAt(idx) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Odstrániť", tint = WarnAmber)
                                }
                            }
                            OutlinedTextField(
                                value = src.name,
                                onValueChange = { editableSources[idx] = src.copy(name = it) },
                                label = { Text("Názov") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = src.url,
                                onValueChange = { editableSources[idx] = src.copy(url = it) },
                                label = { Text("URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        editableSources.add(
                            SourceConfig(
                                id = "src-${System.currentTimeMillis()}",
                                name = "Nový zdroj",
                                url = "https://kompaszliav.sk/produkty/coca-cola",
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pridať zdroj")
                }

                OutlinedTextField(
                    value = maxPagesText,
                    onValueChange = { maxPagesText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Max. stránok na zdroj (1–30)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("ML Kit OCR na obrázky", color = TextPrimary, fontSize = 13.sp)
                    Switch(checked = ocrEnabled, onCheckedChange = { ocrEnabled = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Vyžadovať aj dátum „od“", color = TextPrimary, fontSize = 13.sp)
                    Switch(checked = requireValidFrom, onCheckedChange = { requireValidFrom = it })
                }

                if (validationError != null) {
                    Text(validationError!!, color = WarnAmber, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val invalid = editableSources.firstOrNull {
                        val u = it.url.trim().lowercase()
                        !u.startsWith("http://") && !u.startsWith("https://")
                    }
                    if (invalid != null) {
                        validationError = "Neplatná URL pri zdroji '${invalid.name}' (musí začínať http:// alebo https://)."
                        return@Button
                    }
                    val maxPages = (maxPagesText.toIntOrNull() ?: 15).coerceIn(1, 30)
                    onSave(
                        AppConfig(
                            sources = editableSources.toList(),
                            maxPagesPerSource = maxPages,
                            requireValidFrom = requireValidFrom,
                            ocrEnabled = ocrEnabled,
                        ),
                    )
                },
            ) {
                Text("Uložiť a aktualizovať")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Zrušiť")
            }
        },
    )
}
