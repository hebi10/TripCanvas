package com.hebi.tripcanvas.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.hebi.tripcanvas.BuildConfig
import com.hebi.tripcanvas.monetization.AdFreeBillingState
import com.hebi.tripcanvas.monetization.MONTHLY_PLAN_ID
import com.hebi.tripcanvas.monetization.YEARLY_PLAN_ID
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.theme.TripThemeMode
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.ui.TripPageFrame

@Composable
fun SettingsScreen(
    themeMode: TripThemeMode,
    themeSaving: Boolean,
    themeSaveFailed: Boolean,
    onThemeModeChange: (TripThemeMode) -> Unit,
    onBack: () -> Unit,
    onOpenWorkspacePreview: () -> Unit,
    onOpenDesignSystemPreview: () -> Unit,
    onOpenBackup: () -> Unit,
    billingState: AdFreeBillingState = AdFreeBillingState(),
    onPurchase: (String) -> Unit = {},
    onRestorePurchases: () -> Unit = {},
    onPrivacyOptions: () -> Unit = {},
    privacyOptionsAvailable: Boolean = false
) {
    val p = TripDesign.palette
    val context = LocalContext.current
    TripPageFrame(
        title = "설정",
        onBack = onBack,
        contentSpacing = TripSpacing.md
    ) {
        TripSectionHeading(
            title = "화면 모드",
            supportingText = "라이트·다크·시스템 설정 중 하나를 선택합니다. 저장된 설정은 앱 재실행 후에도 유지됩니다."
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            TripThemeMode.entries.forEach { mode ->
                TripChoiceChip(
                    label = mode.label,
                    selected = themeMode == mode,
                    enabled = !themeSaving,
                    onClick = { if (!themeSaving) onThemeModeChange(mode) }
                )
            }
        }
        if (themeSaving) {
            Text(
                text = "테마 설정 저장 중",
                style = MaterialTheme.typography.bodyMedium,
                color = p.textSecondary
            )
        }
        if (themeSaveFailed) {
            TripErrorState(
                title = "테마를 저장하지 못했습니다",
                description = "선택을 다시 시도해 주세요."
            )
        }
        TripDivider()
        TripSectionHeading(
            title = "여행 기본값",
            supportingText = "새 여행 생성 시 기기 시간대와 기본 통화를 제안합니다."
        )
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "현재 여행의 시간대·기준 통화는 해당 여행 편집 화면에서 변경할 수 있습니다.",
                modifier = Modifier.padding(TripSpacing.md),
                style = MaterialTheme.typography.bodyMedium,
                color = p.textSecondary
            )
        }
        TripDivider()
        TripSectionHeading(
            title = "데이터 관리",
            supportingText = "암호화 백업(.tcb), 첨부 포함 암호화 백업(.tcm), 평문 JSON을 지원합니다. 검증 후 전체 복원할 수 있습니다."
        )
        TripSecondaryButton(
            label = "로컬 백업·복원",
            onClick = onOpenBackup,
            modifier = Modifier.fillMaxWidth()
        )
        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                Text("암호화 백업(.tcb)", style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
                Text("여행 데이터 보호 · 사진·PDF 원본은 제외", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                Text("첨부 포함 암호화 백업(.tcm)", style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
                Text("여행 데이터와 선택한 사진·예약 문서 원본 보호", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                Text("평문 JSON", style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
                Text("암호화되지 않아 예약 확인번호·메모 등 개인정보가 노출될 수 있습니다. 원본 파일과 접근 URI는 제외됩니다.",
                    style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                Text("암호화 백업은 비밀번호 분실 시 복원할 수 없습니다.",
                    style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            }
        }
        TripDivider()
        if (BuildConfig.ADS_CONFIGURED) {
            TripSectionHeading(
                title = "광고 제거",
                supportingText = "Google Play 구독을 통해 광고 없이 이용할 수 있습니다. 자동 갱신 구독이며 언제든 Play에서 취소할 수 있습니다."
            )
            val adFreeLabel = when {
                !billingState.resolved && billingState.message != null -> "구독 상태 확인 필요"
                !billingState.resolved -> "구독 확인 중"
                billingState.adFree -> "광고 제거 구독 활성"
                else -> "광고 포함 무료 이용"
            }
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
                ) {
                    Text(adFreeLabel, style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
                    if (!billingState.adFree && billingState.resolved) {
                        val availablePlans = billingState.plans.filter {
                            it.basePlanId == MONTHLY_PLAN_ID || it.basePlanId == YEARLY_PLAN_ID
                        }.sortedBy { if (it.basePlanId == MONTHLY_PLAN_ID) 0 else 1 }
                        availablePlans.forEach { plan ->
                            val label = if (plan.basePlanId == MONTHLY_PLAN_ID) "월간" else "연간"
                            TripSecondaryButton(
                                label = "$label 광고 제거 · ${plan.price}",
                                onClick = { onPurchase(plan.basePlanId) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (availablePlans.isEmpty()) {
                            Text("현재 Google Play에서 조회된 구매 가능 요금제가 없습니다.",
                                style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                        }
                    }
                }
            }
            billingState.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TripSecondaryButton(
                label = "Google Play에서 구독 관리",
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/account/subscriptions")))
                    }.onFailure {
                        Toast.makeText(context, "구독 관리 페이지를 열지 못했습니다.", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            TripSecondaryButton(
                label = "구매 내역 복원·확인",
                onClick = onRestorePurchases,
                modifier = Modifier.fillMaxWidth()
            )
            if (privacyOptionsAvailable) {
                TripSecondaryButton(
                    label = "광고 개인정보 선택 변경",
                    onClick = onPrivacyOptions,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            TripDivider()
        }
        TripSectionHeading(
            title = "개인정보·앱 정보",
            supportingText = "개인정보처리방침은 외부 브라우저에서 확인할 수 있습니다."
        )
        TripSecondaryButton(
            label = "개인정보처리방침",
            onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://hebi10.github.io/TripCanvas/privacy-policy.html")))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "방침을 열 수 있는 브라우저가 없습니다.", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        if (BuildConfig.DEBUG) {
            TripDivider()
            TripSectionHeading(
                title = "개발용 화면 검수",
                supportingText = "개발용 화면 미리보기입니다. 실제 여행 데이터는 생성·변경하지 않습니다."
            )
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                TripSecondaryButton(
                    label = "여행 작업 공간 미리보기",
                    onClick = onOpenWorkspacePreview,
                    modifier = Modifier.fillMaxWidth()
                )
                TripSecondaryButton(
                    label = "디자인 시스템 미리보기",
                    onClick = onOpenDesignSystemPreview,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text(
            text = "TripCanvas · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.labelMedium,
            color = p.textSecondary
        )
    }
}
