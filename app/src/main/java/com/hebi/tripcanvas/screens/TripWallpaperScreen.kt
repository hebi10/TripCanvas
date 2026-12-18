package com.hebi.tripcanvas.screens

import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.components.TripViewSwitch
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import com.hebi.tripcanvas.wallpaper.WallpaperExportStatus
import com.hebi.tripcanvas.wallpaper.WallpaperExportViewModel
import com.hebi.tripcanvas.wallpaper.WallpaperImage
import com.hebi.tripcanvas.wallpaper.WallpaperImageLine
import com.hebi.tripcanvas.wallpaper.WallpaperImageSpec
import com.hebi.tripcanvas.wallpaper.WallpaperImageStore
import com.hebi.tripcanvas.wallpaper.WallpaperLanguage
import com.hebi.tripcanvas.wallpaper.WallpaperPhrase
import com.hebi.tripcanvas.wallpaper.WallpaperPhrases
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private const val ScheduleLimit = 5
private const val PhraseLimit = 4
private const val InputLimit = 160

@Composable
internal fun TripWallpaperScreen(
    tripId: String,
    initialDate: String?,
    tripRepository: TripRepository,
    itineraryRepository: ItineraryRepository,
    exporter: WallpaperExportViewModel,
    onBack: () -> Unit,
    onAddSchedule: (String) -> Unit,
    savedScheduleDate: String? = null,
    onSavedScheduleDateConsumed: () -> Unit = {}
) {
    var refresh by remember { mutableIntStateOf(0) }
    val tripFlow = remember(tripRepository, tripId, refresh) {
        tripRepository.observeTrip(tripId)
            .map { Result.success(it) }
            .catch { emit(Result.failure(it)) }
    }
    val result by tripFlow.collectAsState(initial = null)
    val trip = result?.getOrNull()
    if (trip != null) {
        WallpaperEditor(
            trip, initialDate, itineraryRepository, exporter, onBack, onAddSchedule,
            savedScheduleDate, onSavedScheduleDateConsumed
        )
    } else {
        TripPageFrame("배경화면 만들기", onBack) {
            when {
                result == null -> TripLoadingState("여행 정보를 불러오는 중")
                result?.isFailure == true -> TripErrorState(
                    title = "여행 정보를 읽지 못했습니다",
                    description = "다시 시도해 주세요.",
                    onRetry = { refresh++ }
                )
                else -> TripEmptyState("여행을 찾을 수 없습니다", "여행 목록에서 다시 확인해 주세요.")
            }
        }
    }
}

@Composable
private fun WallpaperEditor(
    trip: TripEntity,
    initialDate: String?,
    repository: ItineraryRepository,
    exporter: WallpaperExportViewModel,
    onBack: () -> Unit,
    onAddSchedule: (String) -> Unit,
    savedScheduleDate: String?,
    onSavedScheduleDateConsumed: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val start = LocalDate.parse(trip.startDate)
    val end = LocalDate.parse(trip.endDate)
    val defaultDate = remember(trip.id, trip.timeZoneId, start, end) {
        LocalDate.now(ZoneId.of(trip.timeZoneId)).coerceIn(start, end)
    }
    var dateInput by rememberSaveable(trip.id) { mutableStateOf(initialDate ?: defaultDate.toString()) }
    val date = runCatching { LocalDate.parse(dateInput) }.getOrNull()?.takeIf { it in start..end }
        ?: defaultDate
    var dateError by rememberSaveable(trip.id) { mutableStateOf(false) }
    LaunchedEffect(savedScheduleDate) {
        if (savedScheduleDate != null) {
            val savedDate = runCatching { LocalDate.parse(savedScheduleDate) }.getOrNull()
            if (savedDate != null && savedDate in start..end) {
                dateInput = savedScheduleDate
                dateError = false
            }
            onSavedScheduleDateConsumed()
        }
    }
    var phrasesMode by rememberSaveable(trip.id) { mutableStateOf(false) }
    var dark by rememberSaveable(trip.id) { mutableStateOf(true) }
    var showTitle by rememberSaveable(trip.id) { mutableStateOf(false) }
    var showGuides by rememberSaveable(trip.id) { mutableStateOf(true) }
    var showMeaning by rememberSaveable(trip.id) { mutableStateOf(true) }
    var selectedItems by rememberSaveable(trip.id, date) { mutableStateOf(arrayListOf<String>()) }
    var imageTitles by rememberSaveable(trip.id, date) { mutableStateOf(Bundle()) }
    var selectedPhrases by rememberSaveable(trip.id) { mutableStateOf(arrayListOf<String>()) }
    var manualPhrases by rememberSaveable(trip.id) { mutableStateOf(Bundle()) }
    val phraseDraft = rememberSaveableStateHolder()
    val suggested = remember(trip.country, trip.city) { WallpaperPhrases.suggest(trip.country, trip.city) }
    var languageName by rememberSaveable(trip.id) { mutableStateOf(suggested?.name.orEmpty()) }
    val language = WallpaperLanguage.entries.find { it.name == languageName }
    val pack = remember(language) { language?.let(WallpaperPhrases::forLanguage).orEmpty() }
    val bundledLocale = when (language) {
        WallpaperLanguage.ENGLISH -> Locale.ENGLISH
        WallpaperLanguage.JAPANESE -> Locale.JAPANESE
        WallpaperLanguage.CHINESE_SIMPLIFIED -> Locale.SIMPLIFIED_CHINESE
        null -> null
    }
    val orderedPhrases = selectedPhrases.mapNotNull { id ->
        pack.find { it.id == id } ?: manualPhrases.getStringArray(id)?.let {
            WallpaperPhrase(id, it[0], it[1])
        }
    }
    var refresh by remember { mutableIntStateOf(0) }
    val day = key(trip.id, date, refresh) {
        val flow = remember(repository) {
            repository.observeDay(trip.id, date.toString())
                .map { Result.success(it) }
                .catch { emit(Result.failure(it)) }
        }
        flow.collectAsState(initial = null).value
    }
    val items = day?.getOrNull().orEmpty()
    val itemIds = items.mapTo(HashSet()) { it.id }
    val lines = if (phrasesMode) {
        orderedPhrases.map { phrase ->
            WallpaperImageLine(
                primary = phrase.text,
                secondary = phrase.meaning.takeIf { showMeaning && it.isNotBlank() },
                primaryLocale = bundledLocale.takeUnless { manualPhrases.containsKey(phrase.id) }
            )
        }
    } else {
        items.filter { it.id in selectedItems }.map { item ->
            WallpaperImageLine(
                imageTitles.getString(item.id)?.trim() ?: item.title,
                wallpaperTime(item)
            )
        }
    }
    val spec = WallpaperImageSpec(
        heading = if (phrasesMode) "여행지 문장" else date.toString(),
        tripTitle = trip.title.takeIf { showTitle },
        lines = lines,
        dark = dark
    )
    val previewable = lines.isNotEmpty() && lines.none { it.primary.isBlank() }
    val result by produceState<WallpaperPreview?>(null, spec, previewable) {
        if (previewable) {
            val image = withContext(Dispatchers.Default) {
                runCatching { WallpaperImage.render(spec, scale = 0.45f) }
            }
            value = WallpaperPreview(spec, image)
        }
    }
    val preview = result?.takeIf { previewable && it.spec == spec }
    var pendingDocument by rememberSaveable(trip.id) { mutableStateOf<Bundle?>(null) }
    val saving = exporter.state.status == WallpaperExportStatus.Saving
    val useGallery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val snapshot = pendingDocument
        pendingDocument = null
        if (uri != null && snapshot != null) exporter.save(context, snapshot.toImageSpec(), uri)
    }
    val palette = TripDesign.palette
    TripPageFrame(
        title = "배경화면 만들기",
        onBack = onBack,
        contentSpacing = TripSpacing.sm,
        bottomAction = {
            val outcome = when (exporter.state.takeIf { it.spec == spec }?.status) {
                WallpaperExportStatus.Saved -> true
                WallpaperExportStatus.Failed -> false
                else -> null
            }
            if (outcome != null) {
                Text(
                    text = when {
                        !outcome -> "PNG를 저장하지 못했습니다. 저장공간을 확인하고 다시 시도해 주세요."
                        useGallery -> "갤러리에 저장했습니다"
                        else -> "선택한 위치에 저장했습니다"
                    },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (outcome) palette.textPrimary else palette.error
                )
                if (outcome) Caption("기기의 배경화면 설정에서 저장한 PNG를 선택해 주세요.")
            }
            TripPrimaryButton(
                label = if (saving) "PNG 저장 중" else "PNG 저장",
                enabled = !saving && pendingDocument == null && preview?.image?.getOrNull() != null,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (pendingDocument == null && !saving && preview?.image?.getOrNull() != null) {
                        if (useGallery) {
                            exporter.save(context, spec)
                        } else {
                            exporter.pickerOpened()
                            pendingDocument = spec.toBundle()
                            try {
                                createDocument.launch(WallpaperImageStore.fileName())
                            } catch (_: RuntimeException) {
                                pendingDocument = null
                                exporter.pickerFailed(spec)
                            }
                        }
                    }
                }
            )
        }
    ) {
        TripViewSwitch(
            firstLabel = "여행 일정",
            secondLabel = "여행지 문장",
            secondSelected = phrasesMode,
            onFirst = { phrasesMode = false },
            onSecond = { phrasesMode = true }
        )
        if (phrasesMode) {
            TripSectionHeading("여행지 언어", "최대 ${PhraseLimit}개까지 문장을 고르거나 직접 입력하세요.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs), verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                for (option in WallpaperLanguage.entries) {
                    TripChoiceChip(option.label, language == option, onClick = {
                        if (option != language) {
                            languageName = option.name
                            selectedPhrases = ArrayList(selectedPhrases.filter(manualPhrases::containsKey))
                        }
                    })
                }
            }
            if (pack.isNotEmpty()) {
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        pack.forEachIndexed { index, phrase ->
                            if (index > 0) TripDivider()
                            val checked = phrase.id in selectedPhrases
                            WallpaperCheck(
                                label = phrase.text,
                                detail = phrase.meaning,
                                checked = checked,
                                enabled = checked || selectedPhrases.size < PhraseLimit,
                                onCheckedChange = { selectedPhrases = selectedPhrases.toggle(phrase.id, it, PhraseLimit) }
                            )
                        }
                    }
                }
            }
            phraseDraft.SaveableStateProvider(trip.id) {
                ManualPhraseEntry(
                    canAdd = selectedPhrases.size < PhraseLimit,
                    onAdd = { text, meaning ->
                        if (selectedPhrases.size >= PhraseLimit) return@ManualPhraseEntry
                        val id = UUID.randomUUID().toString()
                        manualPhrases = Bundle(manualPhrases).apply { putStringArray(id, arrayOf(text, meaning)) }
                        selectedPhrases = ArrayList(selectedPhrases + id)
                    }
                )
            }
            if (orderedPhrases.isNotEmpty()) {
                TripSectionHeading("문장 순서", "선택한 문장 ${orderedPhrases.size}/${PhraseLimit}개")
                orderedPhrases.forEachIndexed { index, phrase ->
                    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                        Text("${index + 1}. " + phrase.text, style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs), verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                            TripSecondaryButton("위로", onClick = {
                                selectedPhrases = selectedPhrases.move(phrase.id, -1)
                            }, enabled = index > 0)
                            TripSecondaryButton("아래로", onClick = {
                                selectedPhrases = selectedPhrases.move(phrase.id, 1)
                            }, enabled = index < orderedPhrases.lastIndex)
                            TripSecondaryButton("빼기", onClick = {
                                selectedPhrases = selectedPhrases.toggle(phrase.id, false, PhraseLimit)
                                manualPhrases = Bundle(manualPhrases).apply { remove(phrase.id) }
                            })
                        }
                    }
                }
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    WallpaperCheck("한국어 뜻 표시", checked = showMeaning, onCheckedChange = { showMeaning = it })
                }
            }
        } else {
            TripDateField(
                label = "날짜 선택",
                date = date.toString(),
                error = "여행 기간 안에서 날짜를 선택해 주세요.".takeIf { dateError },
                onDateSelected = { input ->
                    val inRange = LocalDate.parse(input) in start..end
                    dateError = !inRange
                    if (inRange) dateInput = input
                }
            )
            when {
                day == null -> TripLoadingState("선택 날짜의 일정을 불러오는 중")
                day.isFailure -> TripErrorState(
                    title = "일정을 읽지 못했습니다",
                    description = "다시 시도해 주세요.",
                    onRetry = { refresh++ }
                )
                items.isEmpty() -> TripEmptyState(
                    title = "이 날짜에는 일정이 없습니다",
                    description = "일정을 추가하거나 다른 날짜를 선택해 주세요.",
                    actionLabel = "일정 추가",
                    onAction = { onAddSchedule(date.toString()) }
                )
                else -> {
                    TripSectionHeading(
                        "담을 일정",
                        "선택 ${lines.size}/${ScheduleLimit}개 · 이미지에 담지 않은 일정 ${items.size - lines.size}개"
                    )
                    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            items.forEachIndexed { index, item ->
                                if (index > 0) TripDivider()
                                val checked = item.id in selectedItems
                                WallpaperCheck(
                                    label = item.title,
                                    detail = wallpaperTime(item),
                                    checked = checked,
                                    enabled = checked || lines.size < ScheduleLimit,
                                    onCheckedChange = {
                                        selectedItems = ArrayList(selectedItems.filter(itemIds::contains))
                                            .toggle(item.id, it, ScheduleLimit)
                                    }
                                )
                                if (checked) {
                                    TripTextField(
                                        value = imageTitles.getString(item.id) ?: item.title,
                                        onValueChange = { text ->
                                            if (text.length <= InputLimit) {
                                                imageTitles = Bundle(imageTitles).apply { putString(item.id, text) }
                                            }
                                        },
                                        label = "이미지에 표시할 일정 제목",
                                        modifier = Modifier.padding(TripSpacing.sm),
                                        isError = imageTitles.getString(item.id)?.isBlank() == true,
                                        supportingText = if (imageTitles.getString(item.id)?.isBlank() == true) {
                                            "표시할 제목을 입력하세요."
                                        } else "원래 일정의 제목은 바뀌지 않습니다.",
                                        singleLine = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        TripDivider()
        TripSectionHeading("잠금화면 미리보기", "1080 × 2400 PNG · 저장 후 기기에서 직접 설정하세요.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs), verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
            TripChoiceChip("밝은 배경", selected = !dark, onClick = { dark = false })
            TripChoiceChip("어두운 배경", selected = dark, onClick = { dark = true })
        }
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column {
                WallpaperCheck("여행 제목 표시", checked = showTitle, onCheckedChange = { showTitle = it })
                TripDivider()
                WallpaperCheck("잠금화면 가이드", checked = showGuides, onCheckedChange = { showGuides = it })
            }
        }
        when {
            lines.isEmpty() -> Caption("이미지에 담을 내용을 먼저 선택해 주세요.")
            !previewable -> Caption("선택한 일정의 이미지용 제목을 입력해 주세요.")
            preview == null -> TripLoadingState("이미지 미리보기를 만드는 중")
            preview.image.isFailure -> Caption("미리보기를 만들지 못했습니다. 내용을 줄이고 다시 시도해 주세요.")
            else -> {
                val bitmap = preview.image.getOrNull()
                if (bitmap == null) {
                    Caption("한 장에 담기에는 내용이 깁니다. 문구를 줄이거나 일부 항목을 빼 주세요.")
                } else {
                    WallpaperPreviewImage(bitmap, dark, showGuides)
                }
            }
        }
        Caption("잠금화면에 표시하고 싶은 내용인지 확인해 주세요. 시계와 여백 가이드는 이미지에 저장되지 않습니다.")
    }
}

private data class WallpaperPreview(val spec: WallpaperImageSpec, val image: Result<Bitmap?>)

@Composable
private fun ManualPhraseEntry(canAdd: Boolean, onAdd: (String, String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var meaning by rememberSaveable { mutableStateOf("") }
    if (!expanded) {
        TripSecondaryButton("문장 직접 입력", onClick = { expanded = true }, enabled = canAdd)
        return
    }
    TripTextField(
        value = input,
        onValueChange = { if (it.length <= InputLimit) input = it },
        label = "현지어 문장",
        singleLine = false
    )
    TripTextField(
        value = meaning,
        onValueChange = { if (it.length <= InputLimit) meaning = it },
        label = "한국어 뜻 (선택)",
        singleLine = false
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs), verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
        TripSecondaryButton("문장 추가", enabled = canAdd && input.isNotBlank(), onClick = {
            onAdd(input.trim(), meaning.trim())
            input = ""
            meaning = ""
            expanded = false
        })
        TripSecondaryButton("닫기", onClick = { expanded = false })
    }
}

@Composable
private fun WallpaperCheck(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    detail: String? = null,
    enabled: Boolean = true
) {
    val palette = TripDesign.palette
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = TripSizes.minimumTouchTarget)
            .background(if (checked) palette.primaryTint else palette.surface)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(horizontal = TripSpacing.md, vertical = TripSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked, onCheckedChange = null, enabled = enabled,
            colors = CheckboxDefaults.colors(
                checkedColor = palette.primaryAction,
                uncheckedColor = palette.fieldOutline,
                checkmarkColor = palette.onPrimaryAction
            )
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
            Text(
                label,
                style = if (checked) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                color = if (enabled) palette.textPrimary else palette.textSecondary
            )
            if (detail != null) Caption(detail)
        }
    }
}

@Composable
private fun WallpaperPreviewImage(bitmap: Bitmap, dark: Boolean, guides: Boolean) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val outline = TripDesign.palette.outline
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier.widthIn(max = 280.dp).fillMaxWidth()
                .aspectRatio(WallpaperImage.Width.toFloat() / WallpaperImage.Height)
                .border(1.dp, outline)
        ) {
            Image(image, contentDescription = "배경화면 이미지 미리보기", modifier = Modifier.fillMaxSize())
            if (guides) {
                val ink = if (dark) Color.White else Color.Black
                Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                    val left = size.width * WallpaperImage.SideSafeFraction
                    val right = size.width - left
                    val top = size.height * WallpaperImage.TopSafeFraction
                    val bottom = size.height * (1f - WallpaperImage.BottomSafeFraction)
                    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                    drawLine(ink.copy(alpha = 0.44f), Offset(left, top), Offset(right, top), pathEffect = dash)
                    drawLine(ink.copy(alpha = 0.44f), Offset(left, bottom), Offset(right, bottom), pathEffect = dash)
                }
                Text(
                    "12:45",
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = maxHeight * 0.10f)
                        .clearAndSetSemantics {},
                    style = MaterialTheme.typography.headlineLarge,
                    color = ink.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = TripDesign.palette.textSecondary)
}

private fun wallpaperTime(item: ItineraryItemEntity): String {
    val start = item.startTime ?: return "시간 미정"
    return item.endTime?.let { "$start–$it" } ?: start
}

private fun ArrayList<String>.toggle(id: String, selected: Boolean, limit: Int): ArrayList<String> =
    when {
        !selected -> ArrayList(this - id)
        id in this || size >= limit -> this
        else -> ArrayList(this + id)
    }

private fun ArrayList<String>.move(id: String, offset: Int): ArrayList<String> {
    val from = indexOf(id)
    val to = from + offset
    if (from !in indices || to !in indices) return this
    return ArrayList(this).apply { add(to, removeAt(from)) }
}

private fun WallpaperImageSpec.toBundle() = Bundle().apply {
    putString("heading", heading)
    putString("tripTitle", tripTitle)
    putStringArrayList("primary", ArrayList(lines.map { it.primary }))
    putStringArrayList("secondary", ArrayList(lines.map { it.secondary.orEmpty() }))
    putStringArrayList("locales", ArrayList(lines.map { it.primaryLocale?.toLanguageTag().orEmpty() }))
    putBoolean("dark", dark)
}

private fun Bundle.toImageSpec() = WallpaperImageSpec(
    heading = getString("heading").orEmpty(),
    tripTitle = getString("tripTitle"),
    lines = getStringArrayList("primary").orEmpty()
        .mapIndexed { index, primary ->
            WallpaperImageLine(
                primary = primary,
                secondary = getStringArrayList("secondary")?.getOrNull(index)?.takeIf { it.isNotBlank() },
                primaryLocale = getStringArrayList("locales")?.getOrNull(index)
                    ?.takeIf { it.isNotBlank() }?.let(Locale::forLanguageTag)
            )
        },
    dark = getBoolean("dark")
)
