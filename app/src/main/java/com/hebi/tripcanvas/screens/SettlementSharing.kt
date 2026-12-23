package com.hebi.tripcanvas.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.SettlementPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SettlementSharing(tripId: String, finance: TripFinanceRepository, expected: SettlementPreview, enabled: Boolean) {
    val palette = TripDesign.palette
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var preview by remember(tripId) { mutableStateOf<SettlementPreview?>(null) }
    var busy by remember(tripId) { mutableStateOf(false) }
    var error by remember(tripId) { mutableStateOf<String?>(null) }

    fun withCurrent(candidate: SettlementPreview, action: () -> Unit) {
        if (busy || !enabled) return
        busy = true
        error = null
        scope.launch {
            try {
                if (finance.currentPreview(tripId) == candidate) {
                    action()
                } else {
                    preview = null
                    error = "내역이 변경됐습니다. 정산 요약을 다시 확인해 주세요."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "정산 요약을 전달할 수 없습니다. 내역과 연결할 앱을 확인해 주세요."
            } finally {
                busy = false
            }
        }
    }

    TripSecondaryButton(
        "정산 요약 보기",
        onClick = { withCurrent(expected) { preview = expected } },
        enabled = enabled && !busy,
        modifier = Modifier.fillMaxWidth()
    )
    if (preview == null) error?.let { Text(it, color = palette.warning) }

    preview?.let { snapshot ->
        var names by remember { mutableStateOf(false) }
        var title by remember { mutableStateOf(false) }
        var dates by remember { mutableStateOf(false) }
        var balances by remember { mutableStateOf(true) }
        val message = remember(snapshot, names, title, dates, balances) {
            snapshot.text(names, title, dates, balances)
        }
        val canSend = enabled && !busy && expected == snapshot
        AlertDialog(
            title = { Text("정산 요약") },
            onDismissRequest = { if (!busy) preview = null },
            shape = MaterialTheme.shapes.medium,
            containerColor = palette.surface,
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                ) {
                    Text(message, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                    TripDivider()
                    Text("포함할 정보", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                        TripChoiceChip(label = "이름", selected = names, onClick = { names = !names }, enabled = canSend)
                        TripChoiceChip(label = "여행명", selected = title, onClick = { title = !title }, enabled = canSend)
                        TripChoiceChip(label = "기간", selected = dates, onClick = { dates = !dates }, enabled = canSend)
                        TripChoiceChip(label = "지불·부담", selected = balances, onClick = { balances = !balances }, enabled = canSend)
                    }
                    if (!names) {
                        Text("화면에서만 표시 · " + snapshot.keyForPreview(),
                            style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                    if (expected != snapshot) Text("내역이 바뀌어 요약을 다시 열어야 합니다.", color = palette.warning)
                    error?.let { Text(it, color = palette.warning) }
                }
            },
            confirmButton = {
                TextButton(enabled = canSend, onClick = {
                    withCurrent(snapshot) {
                        val clip = ClipData.newPlainText("정산 요약", message)
                        clip.description.extras = PersistableBundle().apply {
                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                        }
                        requireNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(clip)
                        preview = null
                        Toast.makeText(context, "정산 요약을 복사했어요.", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("복사") }
                TextButton(enabled = canSend, onClick = {
                    withCurrent(snapshot) {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, message)
                        }
                        context.startActivity(Intent.createChooser(share, "정산 요약 공유"))
                    }
                }) { Text("공유") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { preview = null }) { Text("닫기") } }
        )
    }
}
