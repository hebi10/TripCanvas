package com.hebi.tripcanvas.qa

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hebi.tripcanvas.MainActivity
import com.hebi.tripcanvas.data.local.BookingEntity
import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.ExpenseEntity
import com.hebi.tripcanvas.data.local.ExpenseShareEntity
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripDatabase
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.data.local.TripParticipantEntity
import com.hebi.tripcanvas.data.tripPreferencesRepository
import com.hebi.tripcanvas.designsystem.theme.TripThemeMode
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripCanvas3BScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val navigator = QaUiNavigator(device)

    @Test
    fun financeParticipantsAndBookingScreensAreNavigable() {
        device.executeShellCommand("settings put system font_scale 1.0")
        val db = TripDatabase.get(context)
        runBlocking {
            tripPreferencesRepository(context).completeOnboarding()
            tripPreferencesRepository(context).saveThemeMode(TripThemeMode.Light)
            db.backupDao().replaceAll(
                TripBackupSnapshot(
                    trips = listOf(TripEntity(
                        "qa3b", "제주 동행 여행", "2026-11-10", "2026-11-12",
                        "대한민국", "제주", "Asia/Seoul", "KRW", "", "동행자와 경비 정리", 1L, 1L
                    )),
                    places = emptyList(), itineraries = emptyList(),
                    expenses = listOf(ExpenseEntity(
                        "qa3b-exp", "qa3b", "10.00", "USD",
                        "2026-11-11T09:30:00", "FOOD", "점심 식사", null,
                        1L, 1L, "qa3b-person1", "KRW", "1320", "2026-11-10", "사용자 입력"
                    )),
                    budgets = emptyList(), checklist = emptyList(),
                    participants = listOf(
                        TripParticipantEntity("qa3b-person1", "qa3b", "민재", 1L, 1L),
                        TripParticipantEntity("qa3b-person2", "qa3b", "현지", 2L, 2L)
                    ),
                    shares = listOf(
                        ExpenseShareEntity("qa3b-exp", "qa3b-person1", 6600L, "KRW"),
                        ExpenseShareEntity("qa3b-exp", "qa3b-person2", 6600L, "KRW")
                    ),
                    bookings = listOf(BookingEntity(
                        "qa3b-book", "qa3b", "LODGING", "숙소 예약",
                        "2026-11-11T14:00", "QA-PRIVATE-REF", "체크인 예정", 1L, 1L
                    ))
                )
            )
            db.bookingDao().addAttachment(
                BookingAttachmentEntity(
                    "qa3b-attachment", "qa3b-book",
                    "content://com.hebi.tripcanvas.invalid/booking.pdf",
                    "숙소 예약 확인서.pdf", "application/pdf", 1L
                )
            )
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                awaitText("제주 동행 여행")
                capture("01-home-light")
                click("제주 동행 여행")
                awaitText("경비·정산 열기")
                capture("02-workspace-light")
                click("경비·정산 열기", expectedAfter = "동행자 관리")
                click("동행자 관리", expectedAfter = "로컬 동행자 2명")
                awaitText("로컬 동행자 2명")
                capture("03-participants-light")
                click("동행자 추가")
                awaitText("동행자 이름 *")
                capture("04-participant-editor")
                click("저장", expectedAfter = "이름은 1~80자로 입력해 주세요.")
                awaitText("이름은 1~80자로 입력해 주세요.")
                capture("b01-participant-name-validation")
                assertEquals(2, runBlocking { db.backupDao().snapshot().participants.size })
                click("취소")
                navigator.clickVisible(By.desc("참가자 삭제: 민재"), "참가자 삭제: 민재", "동행자 삭제")
                awaitText("동행자 삭제")
                capture("b02-linked-participant-delete-confirm")
                click("삭제", expectedAfter = "동행자 작업 오류")
                awaitText("동행자 작업 오류")
                awaitText("참가자를 삭제할 수 없습니다. 기존 지출의 결제자 또는 분담 대상인지 확인해 주세요.")
                assertEquals(2, runBlocking { db.backupDao().snapshot().participants.size })
                assertEquals(2, runBlocking { db.backupDao().snapshot().shares.size })
                capture("b03-linked-participant-delete-blocked")
                click("공유 범위 미리보기")
                awaitText("공동 여행 공유 범위 미리보기")
                capture("04a-collaboration-review-local-only")
                click("닫기")
                awaitText("로컬 동행자 2명")
                device.pressBack()
                navigator.clickVisible(By.desc("동행자 정산 보기"), "동행자 정산 보기")
                awaitText("정산 제안 1건")
                awaitText("보낼 사람 현지, 받을 사람 민재, 보낼 금액 KRW 6,600")

                capture("05-settlement-light")
                awaitText("참가자별 지불·부담")
                capture("05a-settlement-member-detail")
                setReview(db, completed = true)
                capture("06-settlement-confirmed")
                click("정산 요약 보기", expectedAfter = "정산 요약")
                awaitText("복사")
                awaitText("공유")
                assertTrue(device.wait(Until.hasObject(By.textContains("B → A  6,600원")), 4000))
                assertFalse(device.hasObject(By.textContains("QA-PRIVATE-REF")))
                capture("f11-settlement-share-preview")
                click("닫기")
                awaitText("검토 완료 취소")
                setReview(db, completed = false)
                awaitText("보낼 사람 현지, 받을 사람 민재, 보낼 금액 KRW 6,600")
                assertFalse(device.hasObject(By.textStartsWith("검토 완료 시각 ")))
                setReview(db, completed = true)
                click("10.00 USD · 환율·분담 설정", expectedAfter = "환율 스냅샷")
                awaitText("환율 스냅샷")
                capture("07-expense-split")
                awaitText("분담 미리보기")
                awaitText("분담 합계: KRW 13,200")
                awaitText("민재 · KRW 6,600")
                awaitText("현지 · KRW 6,600")
                capture("f01-split-preview-light")
                val beforeRateEdit = runBlocking {
                    db.backupDao().snapshot().shares.filter { it.expenseId == "qa3b-exp" }.sortedBy { it.participantId }
                }
                assertEquals(2, beforeRateEdit.size)
                click("환율 변경 및 분담 재계산", expectedAfter = "분담 변경 확인")
                awaitText("기존 결제자와 분담 방식을 유지합니다.")
                capture("f02-rate-recalculate-confirm")
                click("취소")
                awaitText("분담 합계: KRW 13,200")
                assertEquals(beforeRateEdit, runBlocking {
                    db.backupDao().snapshot().shares.filter { it.expenseId == "qa3b-exp" }.sortedBy { it.participantId }
                })
                capture("f03-rate-recalculate-cancel")
                awaitText("환율 스냅샷")
                val rateField = requireNotNull(device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000))
                rateField.setText("1400")
                device.waitForIdle()
                var keyboardVisible = false
                scenario.onActivity { activity ->
                    keyboardVisible = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
                }
                if (keyboardVisible) device.pressBack()
                awaitText("환산 예정 KRW 14,000")
                click("환율 변경 및 분담 재계산", expectedAfter = "분담 변경 확인")
                awaitText("분담 합계가 KRW 800 부족합니다.")
                capture("f12-rate-adjust-difference")
                click("분담 조정", expectedAfter = "변경 저장")
                click("취소")
                assertEquals(beforeRateEdit, runBlocking { db.financeDao().getExpenseShares("qa3b-exp") })
                assertEquals("1320", runBlocking { db.expenseDao().find("qa3b", "qa3b-exp")?.rateToBaseDecimal })
                // Editing the exchange rate can leave the IME focused on phones.
                navigator.clickVisible(By.desc("뒤로"), "환율·분담 설정에서 뒤로", "동행자 정산")
                device.pressBack()
                awaitText("경비·정산 열기")
                navigator.clickVisible(By.desc("경비·정산 열기"), "경비·정산 열기", "동행자 관리")
                awaitText("정산 제안 1건")
                navigator.clickVisible(By.desc("지출 내역 보기"), "지출 내역 보기", "+ 지출 추가")
                click("+ 지출 추가", expectedAfter = "지출 정보")
                awaitText("금액 *")
                awaitText("통화 *")
                capture("f04-expense-form-light")
                device.pressBack()
                awaitText("+ 지출 추가")
                device.pressBack()
                click("보관함 열기", expectedAfter = "여행 준비")
                awaitText("예약 열기")
                clickWorkspaceCard("예약 열기")
                awaitText("예약 1건")
                awaitText("예약 일정 · 2026.11.11 (수) 14:00")
                awaitText("첨부 1개")
                assertFalse("예약 확인번호가 목록에 노출되면 안 됩니다.", device.hasObject(By.textContains("QA-PRIVATE-REF")) ||
                    device.hasObject(By.descContains("QA-PRIVATE-REF")))
                capture("08-bookings-light")
                click("첨부 열기", expectedAfter = "첨부파일을 열 수 없습니다")
                click("취소")
                awaitText("숙소 예약")
                awaitText("첨부 1개")
                assertEquals("qa3b-attachment", runBlocking {
                    db.bookingDao().observeAttachments("qa3b-book").first().single().id
                })
                click("항공")
                awaitText("선택한 유형의 예약이 없습니다")
                capture("08c-bookings-type-filter")
                click("전체")
                awaitText("숙소 예약")
                assertFalse(
                    "삭제는 예약 관리 메뉴에만 노출되어야 합니다.",
                    device.hasObject(By.text("예약 삭제"))
                )
                navigator.clickVisible(By.desc("예약 관리: 숙소 예약"), "예약 관리: 숙소 예약")
                awaitText("예약 삭제")
                capture("08a-booking-overflow-menu")
                click("예약 삭제", expectedAfter = "예약 자료 삭제")
                awaitText("예약 자료 삭제")
                capture("08b-booking-delete-confirm")
                click("취소")
                awaitText("숙소 예약")
                awaitText("첨부 열기")
                click("숙소 예약", expectedAfter = "예약 확인번호")
                awaitText("현지 시각  14:00")
                click("현지 시각  14:00", expectedAfter = "2026-11-11 현지 시각")
                click("취소")
                awaitText("현지 시각  14:00")
                awaitText("예약 확인번호")
                awaitText("확인번호 보기")
                awaitText("첨부 1개")
                awaitText("숙소 예약 확인서.pdf")
                capture("09-booking-edit")
                click("확인번호 보기", expectedAfter = "확인번호 숨기기")
                awaitText("확인번호 숨기기")
                capture("09a-booking-reference-visible")
                click("확인번호 숨기기", expectedAfter = "확인번호 보기")
                awaitText("확인번호 보기")
                click("파일 연결 제거", expectedAfter = "문서 연결 제거")
                awaitText("문서 연결 제거")
                capture("09b-document-detach-confirm")
                click("취소")
                assertEquals(1, runBlocking {
                    db.bookingDao().observeAttachments("qa3b-book").first().size
                })
                click("PDF·이미지 첨부")
                val picked = device.wait(
                    Until.hasObject(By.pkg(java.util.regex.Pattern.compile("(com.android|com.google.android)\\.documentsui"))), 7000
                )
                assertTrue("Document picker did not open", picked)
                capture("10-document-picker")
                device.pressBack()
                awaitText("예약 편집")
                device.pressBack()
                awaitText("예약 자료")
                device.pressBack()
                awaitText("예약 열기")

                runBlocking {
                    tripPreferencesRepository(context).saveThemeMode(TripThemeMode.Dark)
                }
                awaitText("예약 열기")
                capture("11-workspace-dark")
                click("예약 열기")
                awaitText("예약 일정 · 2026.11.11 (수) 14:00")
                capture("11a-bookings-dark")
                device.pressBack()
                awaitText("예약 열기")
                click("경비·정산 열기", expectedAfter = "+ 지출 추가")
                navigator.clickVisible(By.desc("동행자 정산 보기"), "동행자 정산 보기")
                awaitText("정산 제안 1건")
                awaitText("보낼 사람 현지, 받을 사람 민재, 보낼 금액 KRW 6,600")

                capture("12-settlement-dark")
                device.executeShellCommand("settings put system font_scale 1.6")
                SystemClock.sleep(1200)
                scenario.recreate()
                awaitText("동행자 정산")
                awaitText("정산 제안 1건")
                capture("13-settlement-font160")
                device.pressBack()
                click("보관함 열기", expectedAfter = "여행 준비")
                awaitText("예약 열기")
                clickWorkspaceCard("예약 열기")
                awaitText("예약 1건")
                assertBookingFiltersVisible()
                capture("14-bookings-dark-font160")
                navigator.clickVisible(bookingFilter("기타"), "기타 예약 유형", "선택한 유형의 예약이 없습니다")
                assertTrue(
                    "큰 글꼴에서 마지막 예약 유형을 직접 선택할 수 있어야 합니다.",
                    device.wait(Until.hasObject(bookingFilter("기타").checked(true)), 5000)
                )
                assertFalse(device.hasObject(By.text("숙소 예약")))
                capture("14a-bookings-last-filter-font160")
                navigator.clickVisible(bookingFilter("전체"), "전체 예약 유형", "숙소 예약")
                awaitText("첨부 1개")
                click("숙소 예약", expectedAfter = "예약명 *")
                awaitText("예약명 *")
                awaitText("예약 유형")
                capture("b04-booking-form-font160")
                awaitText("예약 확인번호")
                awaitText("확인번호 보기")
                assertFalse("예약 확인번호는 큰 글꼴에서도 기본 비공개여야 합니다.", device.hasObject(By.text("확인번호 숨기기")))
                assertFalse("확인번호 원문이 노출되면 안 됩니다.", device.hasObject(By.textContains("QA-PRIVATE-REF")) ||
                    device.hasObject(By.descContains("QA-PRIVATE-REF")))
                capture("b05-booking-reference-masked-font160")
                awaitText("숙소 예약 확인서.pdf")
                awaitText("파일 연결 제거")
                capture("b06-booking-attachment-font160")
                click("파일 연결 제거", expectedAfter = "문서 연결 제거")
                awaitText("문서 연결 제거")
                capture("b07-booking-detach-font160")
                click("취소")
                assertEquals(1, runBlocking {
                    db.bookingDao().observeAttachments("qa3b-book").first().size
                })
                device.pressBack()
                awaitText("예약 자료")
                device.pressBack()
                click("경비·정산 열기", expectedAfter = "동행자 관리")
                navigator.clickVisible(By.text("동행자 관리"), "동행자 관리", "로컬 동행자 2명")
                awaitText("로컬 동행자 2명")
                capture("b08-participants-font160")
                navigator.clickVisible(By.desc("이름 변경: 민재"), "이름 변경: 민재", "동행자 이름 변경")
                awaitText("동행자 이름 *")
                capture("b09-participant-edit-font160")
                click("취소")
                device.pressBack()
                awaitText("정산 제안 1건")
                navigator.clickVisible(By.desc("지출 내역 보기"), "지출 내역 보기", "+ 지출 추가")
                click("+ 지출 추가", expectedAfter = "지출 정보")
                awaitText("금액 *")
                awaitText("통화 *")
                capture("f05-expense-form-dark-font160")
                device.pressBack()
                awaitText("+ 지출 추가")
            }
        } finally {
            device.executeShellCommand("settings put system font_scale 1.0")
        }
    }

    private fun bookingFilter(label: String) =
        By.checkable(true).clickable(true).hasChild(By.text(label))

    private fun assertBookingFiltersVisible() {
        val labels = listOf("전체", "항공", "숙소", "교통", "입장권", "기타")
        labels.forEach { label ->
            val chip = device.wait(Until.findObject(bookingFilter(label)), 5000)
                ?: throw AssertionError("큰 글꼴에서 예약 유형이 보이지 않습니다: $label")
            val bounds = chip.visibleBounds
            assertTrue(
                "예약 유형이 화면 안에 표시되어야 합니다: $label ($bounds)",
                bounds.width() > 0 && bounds.height() > 0 &&
                    bounds.left >= 0 && bounds.right <= device.displayWidth
            )
        }
    }

    private fun uiSelector(text: String) = when (text) {
        "보낼 사람 현지, 받을 사람 민재, 보낼 금액 KRW 6,600" -> By.desc(text)
        "경비·정산 열기", "보관함 열기", "예약 열기", "저장 장소 관리" -> By.desc(text)
        else -> By.text(text)
    }

    private fun clickWorkspaceCard(label: String, expectedScreenTitle: String? = null) {
        val isBooking = label == "예약 열기"
        val destination = expectedScreenTitle ?: if (isBooking) "예약 1건" else null
        if (isBooking) {
            awaitText(label)
            capture("07a-bookings-card-before-click")
        }
        click(label, expectedAfter = destination)
        if (isBooking) capture("07b-bookings-card-after-click")
    }

    private fun setReview(db: TripDatabase, completed: Boolean) {
        val expected = if (completed) "검토 완료" else "검토 완료로 표시"
        click(if (completed) "검토 완료로 표시" else "검토 완료 취소")
        // During a Room write the same Compose node briefly says "처리 중".
        // Refresh observations, never repeat a user action to force a transition.
        val deadline = SystemClock.uptimeMillis() + 8_000
        do {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                instrumentation.uiAutomation.clearCache()
            }
            if (device.wait(Until.hasObject(By.text(expected)), 500)) {
                val saved = runBlocking { db.backupDao().snapshot().settlements }
                assertEquals(if (completed) listOf("qa3b") else emptyList<String>(), saved.map { it.tripId })
                if (completed) awaitText("검토 완료 취소")
                return
            }
        } while (SystemClock.uptimeMillis() < deadline)
        capture("99-review-failure")
        device.dumpWindowHierarchy(File(output(), "99-review-hierarchy.xml"))
        throw AssertionError("정산 검토 후 표시를 확인할 수 없습니다: $expected")
    }

    private fun click(text: String, expectedAfter: String? = null) {
        awaitText(text)
        try {
            navigator.clickVisible(uiSelector(text), text, expectedAfter)
        } catch (failure: AssertionError) {
            capture("99-click-failure")
            runCatching { device.dumpWindowHierarchy(File(output(), "99-click-hierarchy.xml")) }
            throw failure
        }
    }

    private fun dismissSystemAnr() {
        val popup = device.findObject(By.textContains("isn't responding"))
            ?: device.findObject(By.textContains("응답하지"))
            ?: return
        val close = device.findObject(By.text("Close app"))
            ?: device.findObject(By.text("앱 닫기"))
        if (close != null) close.click() else device.pressBack()
        device.waitForIdle()
        SystemClock.sleep(400)
    }

    private fun awaitText(text: String) {
        dismissSystemAnr()
        if (device.wait(Until.hasObject(uiSelector(text)), 8000)) return
        repeat(7) {
            dismissSystemAnr()
            navigator.scroll(down = true)
            if (device.wait(Until.hasObject(uiSelector(text)), 1100)) return
        }
        repeat(7) {
            dismissSystemAnr()
            navigator.scroll(down = false)
            if (device.wait(Until.hasObject(uiSelector(text)), 1100)) return
        }
        capture("99-failure")
        device.dumpWindowHierarchy(File(output(), "99-hierarchy.xml"))
        throw AssertionError("Expected UI text missing: " + text)
    }

    private fun output(): File = File(
        context.getExternalFilesDir(null), "qa3b"
    ).also { assertTrue(it.exists() || it.mkdirs()) }

    private fun capture(name: String) {
        device.waitForIdle()
        SystemClock.sleep(400)
        assertTrue(device.takeScreenshot(File(output(), name + ".png")))
    }
}
