package com.hebi.tripcanvas.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import com.hebi.tripcanvas.R
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing

@Composable
fun WelcomeScreen(
    onContinue: () -> Unit,
    isSaving: Boolean,
    saveFailed: Boolean
) {
    val p = TripDesign.palette
    val compactHeading = LocalDensity.current.fontScale >= 1.4f
    Surface(modifier = Modifier.fillMaxSize(), color = p.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(TripSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(painterResource(R.drawable.ic_tripcanvas_launcher_foreground),
                    contentDescription = null, modifier = Modifier.size(88.dp))
                Text(
                    text = "TripCanvas",
                    style = MaterialTheme.typography.headlineMedium,
                    color = p.primaryAction
                )
                Spacer(modifier = Modifier.height(TripSpacing.sm))
                Text(
                    text = "여행의 모든 순간을\n하나의 캔버스에.",
                    style = if (compactHeading) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayLarge,
                    color = p.textPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "출발 전에는 일정과 준비물을 챙기고, 여행 중에는 지출과 방문을 남겨보세요. 다녀온 뒤에는 경비를 나누고 사진과 메모를 돌아볼 수 있어요.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = p.textSecondary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "로그인 없이 시작할 수 있어요. 여행 기록은 이 기기에 저장돼요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.textSecondary,
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                if (saveFailed) {
                    TripErrorState(
                        title = "시작 정보를 저장하지 못했습니다",
                        description = "저장에 실패했습니다. 다시 시도해 주세요."
                    )
                }
                TripPrimaryButton(
                    label = if (isSaving) "저장 중" else "여행 시작",
                    onClick = onContinue,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving
                )
            }
        }
    }
}
