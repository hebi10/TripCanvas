package com.hebi.tripcanvas.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.R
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
    val palette = TripDesign.palette
    val heading = if (LocalDensity.current.fontScale >= 1.3f) {
        MaterialTheme.typography.headlineSmall
    } else {
        MaterialTheme.typography.displayLarge
    }
    Surface(modifier = Modifier.fillMaxSize(), color = palette.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = TripSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = TripSpacing.xl),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.md, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_tripcanvas_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(72.dp)
                )
                Text(
                    "TripCanvas",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Text(
                    "여행의 모든 순간을 하나의 캔버스에.",
                    style = heading,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    "일정을 짜고, 지출을 기록하고, 사진과 메모로 여행을 돌아보세요.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.textSecondary,
                    textAlign = TextAlign.Center
                )
                Text(
                    "로그인 없이 이 기기에 여행을 저장해요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                    textAlign = TextAlign.Center
                )
                if (saveFailed) {
                    TripErrorState(
                        title = "시작 정보를 저장하지 못했습니다",
                        description = "다시 시도해 주세요."
                    )
                }
            }
            TripPrimaryButton(
                label = if (isSaving) "저장 중" else "여행 시작",
                onClick = onContinue,
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .padding(vertical = TripSpacing.sm),
                enabled = !isSaving
            )
        }
    }
}
