package com.hebi.tripcanvas.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.backup.BackupPasswordRequired
import com.hebi.tripcanvas.data.backup.EncryptedTripBackup
import com.hebi.tripcanvas.data.backup.PortableAttachmentBackupService
import com.hebi.tripcanvas.data.backup.PortableAttachmentPreview
import com.hebi.tripcanvas.data.backup.PortableAttachmentSourceException
import com.hebi.tripcanvas.data.backup.RestoreCheckpoint
import com.hebi.tripcanvas.data.backup.RestoreSafetyBackupFailed
import com.hebi.tripcanvas.data.backup.TripBackupCodec
import com.hebi.tripcanvas.data.backup.TripBackupService
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripDatabase
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame
import java.io.IOException
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val DATA_BACKUP_SCOPE = "여행 데이터 (.tcb) · 사진·예약 문서 원본 제외"
private const val MEDIA_BACKUP_SCOPE = "첨부 포함 (.tcm) · 사진·예약 문서 원본 포함"

@Composable
fun BackupScreen(
    database: TripDatabase,
    tripRepository: TripRepository,
    onOpenTrip: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val service = remember(context, database) {
        TripBackupService(context.applicationContext, database)
    }
    val mediaService = remember(context, database) {
        PortableAttachmentBackupService(context.applicationContext, database)
    }
    val scope = rememberCoroutineScope()
    val p = TripDesign.palette
    val existing by remember(tripRepository) { tripRepository.trips }
        .collectAsState(initial = null)
    var movingTrip by rememberSaveable { mutableStateOf(false) }
    if (movingTrip) {
        TripTransferScreen(
            trips = existing,
            service = mediaService,
            onOpenTrip = { id ->
                movingTrip = false
                onOpenTrip(id)
            },
            onBack = { movingTrip = false }
        )
        return
    }
    var pending by remember { mutableStateOf<TripBackupSnapshot?>(null) }
    var pendingCheckpoint by remember { mutableStateOf<RestoreCheckpoint?>(null) }
    var checkpointAvailable by remember { mutableStateOf(false) }
    var deleteCheckpointDialog by remember { mutableStateOf(false) }
    var cleanupMediaDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var warnPlaintext by remember { mutableStateOf(false) }
    val feedback = remember { BringIntoViewRequester() }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var exportDialog by remember { mutableStateOf(false) }
    var sourceError by remember { mutableStateOf<String?>(null) }
    var checkingSources by remember { mutableStateOf(false) }
    var mediaExportDialog by remember { mutableStateOf(false) }
    var mediaImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingMedia by remember { mutableStateOf<PendingMediaRestore?>(null) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    var mediaPassword by remember { mutableStateOf<CharArray?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            exportPassword?.fill('\u0000')
            mediaPassword?.fill('\u0000')
            pendingMedia?.password?.fill('\u0000')
        }
    }
    BackHandler(enabled = busy) {}

    suspend fun refreshCheckpointAvailability() {
        try {
            checkpointAvailable = service.hasRestoreCheckpoint()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            checkpointAvailable = false
        }
    }
    LaunchedEffect(service) { refreshCheckpointAvailability() }

    fun previewCheckpoint() {
        if (busy) return
        busy = true
        error = null
        status = null
        pending = null
        pendingCheckpoint = null
        scope.launch {
            try {
                val checkpoint = service.previewRestoreCheckpoint()
                pendingCheckpoint = checkpoint
                pending = checkpoint.snapshot
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "안전 백업을 열지 못했습니다. 파일이 없거나 손상되었을 수 있습니다. 현재 데이터는 변경되지 않았습니다."
                refreshCheckpointAvailability()
            } finally {
                busy = false
            }
        }
    }

    fun saveBackup(uri: Uri?, encrypted: Boolean, password: CharArray?) {
        if (uri == null) {
            password?.fill('\u0000')
            error = null
            status = "파일 저장을 취소했습니다. 기존 여행 데이터는 변경되지 않았습니다."
            return
        }
        if (busy || (encrypted && password == null)) {
            password?.fill('\u0000')
            error = "백업을 다시 시작해 주세요. 암호화 비밀번호 없이 파일을 저장하지 않습니다."
            return
        }
        busy = true
        error = null
        status = null
        scope.launch {
            try {
                val saved = if (encrypted) service.exportEncrypted(uri, requireNotNull(password))
                    else service.export(uri)
                status = "백업 완료: 여행 " + saved.trips.size + "개, 전체 자료 " +
                    saved.totalRows + "건"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalArgumentException) {
                error = "백업 데이터 용량 또는 비밀번호를 확인해 주세요."
            } catch (_: Exception) {
                error = "파일 저장에 실패했습니다. 저장 공간과 접근 권한을 확인하고 불완전한 백업 파일은 사용하지 마세요."
            } finally {
                password?.fill('\u0000')
                busy = false
            }
        }
    }

    fun previewMedia(uri: Uri, password: CharArray) {
        if (busy) {
            password.fill('\u0000')
            return
        }
        busy = true
        error = null
        status = null
        pending = null
        pendingCheckpoint = null
        pendingMedia?.password?.fill('\u0000')
        pendingMedia = null
        var transferred = false
        scope.launch {
            try {
                val preview = mediaService.preview(uri, password)
                pendingMedia = PendingMediaRestore(uri, preview, password)
                transferred = true
                status = "첨부 백업 검증을 완료했습니다. 내용을 확인한 뒤 복원을 승인해 주세요."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "비밀번호가 올바르지 않거나 첨부 백업 파일이 손상되었거나 지원되지 않습니다. 기존 데이터는 변경되지 않았습니다."
            } finally {
                if (!transferred) password.fill('\u0000')
                busy = false
            }
        }
    }

    fun previewBackup(uri: Uri, password: CharArray? = null) {
        if (busy) {
            password?.fill('\u0000')
            return
        }
        busy = true
        error = null
        status = null
        pending = null
        pendingCheckpoint = null
        scope.launch {
            try {
                pending = service.preview(uri, password)
                status = "복원할 내용을 확인한 뒤 최종 적용을 선택해 주세요."
            } catch (_: BackupPasswordRequired) {
                importUri = uri
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                error = "파일을 열지 못했습니다. 파일 접근 권한을 확인해 주세요."
            } catch (failed: IllegalArgumentException) {
                error = if (failed.message?.contains("허용 범위") == true) {
                    "파일 크기가 10MB 제한을 초과했습니다."
                } else {
                    "비밀번호가 올바르지 않거나 백업 파일이 손상되었거나 지원하지 않는 버전입니다."
                }
            } catch (_: Exception) {
                error = "백업 파일을 검증하지 못했습니다."
            } finally {
                password?.fill('\u0000')
                busy = false
            }
        }
    }

    val encryptedPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = exportPassword
        exportPassword = null
        saveBackup(uri, encrypted = true, password = password)
    }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> saveBackup(uri, encrypted = false, password = null) }

    val mediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = mediaPassword
        mediaPassword = null
        if (uri == null) {
            password?.fill('\u0000')
            error = null
            status = "파일 저장을 취소했습니다. 기존 여행 데이터는 변경되지 않았습니다."
        } else if (busy || password == null) {
            password?.fill('\u0000')
            error = "첨부 백업을 다시 시작해 주세요. 비밀번호 없이 저장하지 않습니다."
        } else {
            busy = true
            error = null
            status = null
            scope.launch {
                try {
                    val result = mediaService.export(uri, password)
                    status = "첨부 포함 백업 완료: 여행 " + result.trips + "개, 원본 " + result.files + "개"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failed: PortableAttachmentSourceException) {
                    error = failed.message
                } catch (_: Exception) {
                    error = "첨부 백업에 실패했습니다. 파일 형식·용량·원본 접근 권한 및 새 저장 위치를 확인하세요. 불완전한 백업 파일은 사용하지 마세요."
                } finally {
                    password.fill('\u0000')
                    busy = false
                }
            }
        }
    }

    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            error = null
            status = "파일 선택을 취소했습니다. 기존 여행 데이터는 변경되지 않았습니다."
        } else {
            previewBackup(uri)
        }
    }

    val mediaImportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            error = null
            status = "파일 선택을 취소했습니다. 기존 여행 데이터는 변경되지 않았습니다."
        } else if (!busy) {
            mediaImportUri = uri
        }
    }

    if (exportDialog) {
        BackupPasswordDialog(
            exporting = true,
            onDismiss = { exportDialog = false },
            fileScope = DATA_BACKUP_SCOPE,
            onConfirm = { password ->
                exportDialog = false
                exportPassword?.fill('\u0000')
                exportPassword = password
                encryptedPicker.launch("TripCanvas_backup_" + LocalDate.now().toString() + ".tcb")
            }
        )
    }
    if (mediaExportDialog) {
        BackupPasswordDialog(
            exporting = true,
            onDismiss = { mediaExportDialog = false },
            fileScope = MEDIA_BACKUP_SCOPE,
            onConfirm = { password ->
                mediaExportDialog = false
                mediaPassword?.fill('\u0000')
                mediaPassword = password
                mediaPicker.launch("TripCanvas_media_" + LocalDate.now().toString() + ".tcm")
            }
        )
    }
    mediaImportUri?.let { uri ->
        BackupPasswordDialog(
            exporting = false,
            fileScope = MEDIA_BACKUP_SCOPE,
            onDismiss = {
                mediaImportUri = null
                status = "복원을 취소했습니다. 기존 여행 데이터는 유지됩니다."
            },
            onConfirm = { password ->
                mediaImportUri = null
                previewMedia(uri, password)
            }
        )
    }
    importUri?.let { uri ->
        BackupPasswordDialog(
            exporting = false,
            fileScope = DATA_BACKUP_SCOPE,
            onDismiss = {
                importUri = null
                status = "복원을 취소했습니다. 기존 여행 데이터는 유지됩니다."
            },
            onConfirm = { password ->
                importUri = null
                previewBackup(uri, password)
            }
        )
    }

    if (warnPlaintext) {
        TripConfirmDialog(
            title = "암호화 없이 저장할까요?",
            message = "예약 확인번호, 동행자 정보와 개인 메모를 누구나 읽을 수 있습니다. " +
                "사진과 예약 문서 원본, 기기별 파일 주소는 제외됩니다.",
            confirmLabel = "평문 파일 저장 계속",
            onConfirm = {
                warnPlaintext = false
                exportPicker.launch("TripCanvas_backup_" + LocalDate.now().toString() + ".json")
            },
            onDismiss = { warnPlaintext = false }
        )
    }

    TripPageFrame(title = "백업·복원", onBack = { if (!busy) onBack() }, contentSpacing = TripSpacing.md) {
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                TripSectionHeading(
                    title = "다른 기기로 이동",
                    supportingText = "여행 한 건의 데이터와 선택한 원본을 암호화해 옮겨요."
                )
                TripSecondaryButton(
                    label = "여행 한 건 옮기기",
                    onClick = { movingTrip = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        TripSectionHeading(
                title = "모든 여행 백업·복원",
            supportingText = existing?.let { "이 기기에 저장된 여행 ${it.size}개" }
                ?: "기기에 저장된 여행을 확인하고 있어요."
        )
        TripSectionHeading(title = "로컬 데이터 백업")
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                TripSectionHeading(
                    title = "여행 데이터만",
                    supportingText = "일정·경비·메모를 비밀번호로 암호화해요. 사진·예약 문서 원본은 제외돼요."
                )
                TripPrimaryButton(
                    label = "여행 데이터만 암호화 백업",
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { exportDialog = true }
                )
                TripDivider()
                TripSectionHeading(
                    title = "사진·문서 원본 포함",
                    supportingText = "여행 데이터와 사진·예약 문서 원본을 함께 비밀번호로 암호화해요."
                )
                sourceError?.let { TripErrorState(title = "첨부 확인 필요", description = it) }
                TripSecondaryButton(
                    label = if (checkingSources) "원본 확인 중" else "첨부 포함 암호화 백업 내보내기",
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!busy) {
                            busy = true
                            checkingSources = true
                            sourceError = null
                            status = null
                            error = null
                            scope.launch {
                                try {
                                    mediaService.checkSources()
                                    mediaExportDialog = true
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failed: PortableAttachmentSourceException) {
                                    sourceError = failed.message
                                } catch (_: Exception) {
                                    sourceError = "원본을 확인하지 못했습니다. 기기 저장소를 확인해 주세요."
                                } finally {
                                    checkingSources = false
                                    busy = false
                                }
                            }
                        }
                    }
                )
                Text(
                    "복원할 때 백업 비밀번호가 필요해요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
                BackupDetails(
                    title = "파일 형식과 용량",
                    details = listOf(
                        "여행 데이터(.tcb) · 데이터 형식 v${TripBackupCodec.VERSION} · 최대 ${TripBackupCodec.MAX_BYTES / 1024 / 1024}MiB. " +
                            "원본이 필요하면 첨부 포함 백업을 선택하세요.",
                        "첨부 포함(.tcm) · 원본 1~100개, 파일당 10MiB, 합계 20MiB까지 저장해요. " +
                            "열 수 없는 원본은 먼저 다시 연결해 주세요."
                    )
                )
            }
        }
        TripSecondaryButton(
            label = if (advanced) "고급 옵션 접기" else "고급 옵션 · 평문 JSON",
            onClick = { advanced = !advanced },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )
        if (advanced) {
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(TripSpacing.md), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                    TripSectionHeading(
                        title = "평문 JSON (.json)",
                        supportingText = "암호화되지 않아 예약번호와 개인 메모가 노출될 수 있어요. " +
                            "사진·예약 문서 원본과 기기별 파일 주소는 제외돼요."
                    )
                    TripSecondaryButton(
                        label = "평문 JSON 내보내기",
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { warnPlaintext = true }
                    )
                }
            }
        }
        TripSectionHeading(
            title = "백업 복원",
            supportingText = "파일을 검증한 뒤 복원할 내용과 교체 범위를 확인해요."
        )
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                Text(
                    "복원하면 이 기기의 모든 여행이 백업에 담긴 여행으로 교체됩니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.textPrimary
                )
                Text(
                    "여행 데이터 · 암호화 .tcb 또는 평문 .json · 사진·예약 문서 원본 제외",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.textSecondary
                )
                TripSecondaryButton(
                    label = "백업 파일 선택 및 검증",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = {
                        importPicker.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream")
                        )
                    }
                )
                Text(MEDIA_BACKUP_SCOPE, style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
                TripSecondaryButton(
                    label = "첨부 포함 백업 선택 및 검증",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    onClick = { mediaImportPicker.launch(arrayOf("application/octet-stream", "*/*")) }
                )
                BackupDetails(
                    title = "복원 방법과 보관 용량",
                    details = listOf(
                        "여행 데이터는 .tcb 또는 JSON, 사진·문서 원본까지 복원하려면 .tcm을 선택하세요.",
                        "현재 상태의 안전 백업을 저장하고 검증한 뒤에 여행 데이터를 교체합니다.",
                        "복원하거나 가져온 원본은 앱 저장소에 최대 200MiB까지 보관합니다. 앱이나 앱 데이터를 지우면 사라집니다."
                    )
                )
            }
        }
        TripSectionHeading(
            title = "복원 전 안전 백업",
            supportingText = "최근 데이터 교체 직전 상태 1개를 이 기기에 암호화해 보관합니다."
        )
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                Text(
                    if (checkpointAvailable) "복구용 안전 백업이 있습니다." else "아직 안전 백업이 없습니다.",
                    style = MaterialTheme.typography.titleMedium,
                    color = p.textPrimary
                )
                TripSecondaryButton(
                    label = "안전 백업 확인 및 복구",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = checkpointAvailable && !busy,
                    onClick = { previewCheckpoint() }
                )
                if (checkpointAvailable) {
                    TripSecondaryButton(
                        label = "안전 백업 삭제",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = { deleteCheckpointDialog = true }
                    )
                }
                BackupDetails(
                    title = "안전 백업 보관 범위",
                    details = listOf(
                        "이 기기에 여행 데이터와 원본 연결 정보를 보관합니다. 사진과 문서 원본은 따로 보관해 주세요.",
                        "여행을 삭제해도 남을 수 있으며 다음 복원 때 교체됩니다. 앱이나 앱 데이터를 지우면 사라집니다."
                    )
                )
            }
        }
        TripSectionHeading(
            title = "복원 파일 관리",
            supportingText = "현재 여행이나 안전 백업에서 사용 중인 파일과 외부 원본은 유지합니다."
        )
        TripSecondaryButton(
            label = "사용하지 않는 복원 파일 정리",
            modifier = Modifier.fillMaxWidth(),
            enabled = !busy,
            onClick = { cleanupMediaDialog = true }
        )
        if (busy || status != null || error != null) {
            Column(Modifier.fillMaxWidth().bringIntoViewRequester(feedback)) {
                if (busy) TripLoadingState("파일을 처리하는 중")
                status?.let {
                    Text(
                        it,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.textPrimary
                    )
                }
                error?.let {
                    TripErrorState(
                        title = "백업·복원 오류",
                        description = it,
                        onRetry = { error = null },
                        actionLabel = "닫기"
                    )
                }
            }
            LaunchedEffect(status, error, busy) {
                if (!busy && (status != null || error != null)) feedback.bringIntoView()
            }
        }
    }

    if (cleanupMediaDialog) {
        TripConfirmDialog(
            title = "사용하지 않는 복원 파일 정리",
            message = "현재 여행과 안전 백업에서 참조하지 않는 앱 내부 복원 파일 묶음만 삭제합니다. 외부 원본 파일은 삭제하지 않습니다.",
            confirmLabel = "복원 파일 정리",
            destructive = true,
            enabled = !busy,
            onDismiss = { if (!busy) cleanupMediaDialog = false },
            onConfirm = {
                if (!busy) {
                    busy = true
                    error = null
                    status = null
                    scope.launch {
                        try {
                            val deleted = mediaService.cleanupUnused(service)
                            cleanupMediaDialog = false
                            status = "사용하지 않는 복원 파일 " + deleted + "개를 정리했습니다."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "복원 파일 참조를 확인하지 못했거나 정리할 수 없습니다. 안전 백업을 확인해 주세요."
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        )
    }

    if (deleteCheckpointDialog) {
        TripConfirmDialog(
            title = "안전 백업 삭제",
            message = "복구용 안전 백업만 삭제합니다. 현재 여행 데이터와 외부 원본 파일은 변경되지 않습니다.",
            confirmLabel = "안전 백업 삭제",
            destructive = true,
            enabled = !busy,
            onDismiss = { if (!busy) deleteCheckpointDialog = false },
            onConfirm = {
                if (!busy) {
                    busy = true
                    error = null
                    status = null
                    scope.launch {
                        try {
                            service.deleteRestoreCheckpoint()
                            deleteCheckpointDialog = false
                            status = "안전 백업을 삭제했습니다."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "안전 백업을 삭제하지 못했습니다."
                        } finally {
                            busy = false
                            refreshCheckpointAvailability()
                        }
                    }
                }
            }
        )
    }

    pendingMedia?.let { request ->
        TripConfirmDialog(
            title = "첨부 파일 포함 전체 복원",
            message = "검증 완료: 여행 " + request.preview.snapshot.trips.size +
                "개, 데이터 " + request.preview.snapshot.totalRows +
                "건, 사진·예약 원본 " + request.preview.media.size + "개.\n\n" +
                "현재 여행 데이터 전체를 교체합니다. 기존 상태를 안전 백업에 저장한 후에만 진행하며, " +
                "첨부 원본은 앱 전용 저장소에 새로 복사합니다. 진행하시겠습니까?",
            confirmLabel = if (busy) "복원 중" else "모든 여행 교체 및 첨부 복원",
            destructive = true,
            enabled = !busy,
            onDismiss = {
                if (!busy) {
                    request.password.fill('\u0000')
                    pendingMedia = null
                    status = "복원을 취소했습니다. 기존 여행 데이터는 유지됩니다."
                }
            },
            onConfirm = {
                if (!busy) {
                    busy = true
                    status = null
                    error = null
                    // Ownership transfers to this coroutine; the dialog is disabled while busy.
                    pendingMedia = null
                    scope.launch {
                        try {
                            mediaService.restore(request.uri, request.password, request.preview, service)
                            status = "첨부 포함 복원을 완료했습니다. 이전 상태는 안전 백업에서 확인할 수 있습니다."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: RestoreSafetyBackupFailed) {
                            error = "안전 백업을 저장하거나 검증하지 못해 복원을 중단했습니다. 기존 데이터는 변경되지 않았습니다."
                        } catch (_: Exception) {
                            error = "첨부 복원에 실패했습니다. 저장 공간과 백업 파일을 확인하세요. 기존 데이터는 변경되지 않았습니다."
                        } finally {
                            request.password.fill('\u0000')
                            busy = false
                            refreshCheckpointAvailability()
                        }
                    }
                }
            }
        )
    }

    pending?.let { snapshot ->
        val checkpoint = pendingCheckpoint
        val savedAt = checkpoint?.let {
            DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(it.createdAtMillis))
        }
        TripConfirmDialog(
            title = if (checkpoint == null) "현재 데이터 전체 교체" else "복원 전 상태로 복구",
            message = (if (checkpoint == null) "파일 검증 완료: " else "안전 백업 저장 시각: " + savedAt + "\n") +
                "여행 " + snapshot.trips.size +
                "개, 장소 " + snapshot.places.size +
                "개, 일정 " + snapshot.itineraries.size +
                "개, 경비 " + snapshot.expenses.size +
                "개, 예산 " + snapshot.budgets.size +
                "개, 준비물 " + snapshot.checklist.size +
                "개, 동행자 " + snapshot.participants.size +
                "명, 분담 " + snapshot.shares.size +
                "건, 예약 " + snapshot.bookings.size + "건.\n\n" +
                "이 기기에서 " + (existing?.let { "여행 ${it.size}개" } ?: "모든 여행") + " 및 연결된 데이터를 모두 " +
                "교체합니다. 교체 직전의 현재 상태를 기기 내부 안전 백업으로 저장합니다. " +
                "기존 안전 백업 1개는 새 상태로 교체되며 원본 첨부 파일은 복구하지 않습니다. 진행하시겠습니까?",
            confirmLabel = if (busy) "복원 중" else if (checkpoint == null) "모든 여행 교체" else "안전 백업 복구",
            destructive = true,
            enabled = !busy,
            onDismiss = {
                if (!busy) {
                    pending = null
                    pendingCheckpoint = null
                    status = "복원을 취소했습니다. 기존 여행 데이터는 유지됩니다."
                }
            },
            onConfirm = {
                if (!busy) {
                    busy = true
                    error = null
                    status = null
                    scope.launch {
                        try {
                            if (checkpoint == null) service.restore(snapshot)
                            else service.restoreCheckpoint(checkpoint)
                            pending = null
                            pendingCheckpoint = null
                            status = if (checkpoint == null) "복원이 완료되었습니다. 복원 직전 상태는 안전 백업에서 확인할 수 있습니다."
                                else "안전 백업 복구가 완료되었습니다. 교체 직전 상태도 새 안전 백업에 보관했습니다."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: RestoreSafetyBackupFailed) {
                            pending = null
                            pendingCheckpoint = null
                            error = "안전 백업을 저장하거나 검증하지 못해 복원을 중단했습니다. 기존 데이터는 변경되지 않았습니다."
                        } catch (_: Exception) {
                            pending = null
                            pendingCheckpoint = null
                            error = "복원에 실패했습니다. 기존 데이터는 변경되지 않았습니다."
                        } finally {
                            busy = false
                            refreshCheckpointAvailability()
                        }
                    }
                }
            }
        )
    }
}


@Composable
private fun BackupDetails(title: String, details: List<String>) {
    val palette = TripDesign.palette
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .heightIn(min = TripSizes.minimumTouchTarget)
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
        ) {
            Text(title, modifier = Modifier.weight(1f, fill = false), color = palette.primaryAction)
            Icon(
                imageVector = TripIcons.ChevronRight,
                contentDescription = null,
                modifier = Modifier.rotate(if (expanded) 90f else 0f),
                tint = palette.primaryAction
            )
        }
        if (expanded) {
            details.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            }
        }
    }
}

private data class PendingMediaRestore(
    val uri: Uri,
    val preview: PortableAttachmentPreview,
    val password: CharArray
)

@Composable
internal fun BackupPasswordDialog(
    exporting: Boolean,
    onDismiss: () -> Unit,
    fileScope: String? = null,
    onConfirm: (CharArray) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val valid = password.length in EncryptedTripBackup.MIN_PASSWORD_LENGTH..EncryptedTripBackup.MAX_PASSWORD_LENGTH &&
        password.any { !it.isWhitespace() } && (!exporting || password == confirmation)
    val palette = TripDesign.palette
    val dismiss = {
        password = ""
        confirmation = ""
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = dismiss,
        shape = MaterialTheme.shapes.medium,
        containerColor = palette.surface,
        title = { Text(if (exporting) "암호화 백업 비밀번호 설정" else "암호화 백업 비밀번호 입력") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                if (fileScope != null) {
                    Text(fileScope, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                }
                Text(if (exporting) "12~128자의 충분히 긴 비밀번호를 설정하세요. 분실 시 복원할 수 없습니다."
                    else "백업을 생성할 때 설정한 비밀번호를 입력해 주세요.")
                TripTextField(
                    value = password,
                    onValueChange = { if (it.length <= EncryptedTripBackup.MAX_PASSWORD_LENGTH) password = it },
                    label = "백업 비밀번호",
                    supportingText = if (password.isNotEmpty() && password.length < EncryptedTripBackup.MIN_PASSWORD_LENGTH)
                        "12자 이상 입력해 주세요." else null,
                    isError = password.isNotEmpty() && password.length < EncryptedTripBackup.MIN_PASSWORD_LENGTH,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                if (exporting) {
                    TripTextField(
                        value = confirmation,
                        onValueChange = { if (it.length <= EncryptedTripBackup.MAX_PASSWORD_LENGTH) confirmation = it },
                        label = "비밀번호 확인",
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        supportingText = if (confirmation.isNotEmpty() && confirmation != password)
                            "비밀번호가 일치하지 않습니다." else null,
                        isError = confirmation.isNotEmpty() && confirmation != password
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val selected = password.toCharArray()
                password = ""
                confirmation = ""
                onConfirm(selected)
            }) { Text(if (exporting) "저장 위치 선택" else "비밀번호 확인 및 검증") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("취소") } }
    )
}
