package com.hebi.tripcanvas.qa

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hebi.tripcanvas.MainActivity
import com.hebi.tripcanvas.TripApp
import com.hebi.tripcanvas.data.local.*
import com.hebi.tripcanvas.data.tripPreferencesRepository
import com.hebi.tripcanvas.designsystem.theme.TripThemeMode
import com.hebi.tripcanvas.screens.LocalTripClock
import java.io.File
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** One itinerary at three local times. Only the data and UI clock come from the test.
 * The Android system clock, window, production routes and Room queries stay intact. */
internal class JejuJourneyCapture(
    private val context: Context,
    private val database: TripDatabase,
    private val device: UiDevice
) {
    private val navigator = QaUiNavigator(device)
    private val zone = ZoneId.of("Asia/Seoul")
    private val folder = File(context.getExternalFilesDir(null), "qa")
    private val title = "제주 주말 여행"
    private val id = "jeju"
    private fun local(value: String) = LocalDateTime.parse("2027-05-$value").atZone(zone).toInstant()

    private fun handleLauncherDialog() {
        // On a fresh CI emulator the launcher may already be unresponsive at boot.
        // "Wait" schedules the same dialog again, even while the map is rendering.
        // Match only this system dialog and only act on a button within that panel.
        val title = By.res("android", "alertTitle").text("Pixel Launcher isn't responding")
        val panel = device.findObject(By.res("android", "parentPanel").hasDescendant(title)) ?: return
        val action = if (Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") {
            By.res("android", "aerr_close").text("Close app")
        } else {
            By.res("android", "aerr_wait").text("Wait")
        }
        panel.findObject(action)?.click()
        assertTrue("Pixel Launcher still obscures the app", device.wait(Until.gone(title), 3000))
        device.waitForIdle()
    }

    private fun visible(text: String) {
        val deadline = SystemClock.uptimeMillis() + 12_000
        do {
            handleLauncherDialog()
            if (device.wait(Until.hasObject(By.text(text)), 1000)) return
        } while (SystemClock.uptimeMillis() < deadline)
        save("jeju-failure")
        device.dumpWindowHierarchy(File(folder, "jeju-failure.xml"))
        throw AssertionError("Missing $text")
    }

    private fun open(label: String, marker: String, description: Boolean = false) {
        handleLauncherDialog()
        navigator.clickVisible(if (description) By.desc(label) else By.text(label), label)
        visible(marker)
    }

    // Fixed app bars can sit entirely inside the scroll navigator's edge margins
    // on a tablet. Tap the visible app control itself and verify its destination.
    private fun fixedAction(label: String, marker: String, description: Boolean = false) {
        handleLauncherDialog()
        val selector = if (description) By.desc(label) else By.text(label)
        val node = device.wait(Until.findObject(selector.pkg(context.packageName)), 8000)
            ?: throw AssertionError("Missing app action: $label")
        val control = generateSequence(node) { it.parent }.take(12).firstOrNull { it.isClickable }
            ?: throw AssertionError("No button for $label")
        assertTrue("Unavailable action $label", control.isEnabled && !control.visibleBounds.isEmpty)
        control.click()
        device.waitForIdle()
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
        }
        visible(marker)
    }

    private fun save(name: String) {
        device.waitForIdle()
        SystemClock.sleep(400)
        if (name != "jeju-failure") handleLauncherDialog()
        assertTrue(folder.isDirectory || folder.mkdirs())
        assertTrue("Screenshot $name", device.takeScreenshot(File(folder, "$name.png")))
    }

    private fun stage(
        whenLocal: String,
        data: TripBackupSnapshot,
        beforeLaunch: () -> Unit = {},
        clock: Clock = Clock.fixed(local(whenLocal), zone),
        actions: (ActivityScenario<MainActivity>) -> Unit
    ) {
        runBlocking { database.backupDao().replaceAll(data) }
        beforeLaunch()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalTripClock provides clock) {
                        TripApp(onThemeResolved = {})
                    }
                }
            }
            visible(title)
            try {
                actions(scenario)
            } catch (failure: AssertionError) {
                save("jeju-failure")
                device.dumpWindowHierarchy(File(folder, "jeju-failure.xml"))
                throw failure
            }
        }
    }

    // Reuse the real route and map just captured as local travel documents.
    private fun captureUri(name: String): android.net.Uri {
        val root = File(context.filesDir, "restored_media").apply { mkdirs() }
        val copy = File.createTempFile("jeju-", ".png", root)
        File(folder, "$name.png").inputStream().use { source ->
            copy.outputStream().use { sink -> source.copyTo(sink) }
        }
        return FileProvider.getUriForFile(context, context.packageName + ".restoredmedia", copy)
    }

    private fun attachCapture(name: String, title: String) {
        val uri = captureUri(name)
        runBlocking {
            database.bookingDao().addAttachment(
                BookingAttachmentEntity(name, "lodge", uri.toString(), title, "image/png", 1L)
            )
        }
    }

    private fun awaitMap() {
        // Only the rendered map exposes the ready description.
        val ready = By.desc("지도 렌더링 완료 · OpenFreeMap · OpenStreetMap")
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (!device.wait(Until.hasObject(ready), 2_000) && SystemClock.uptimeMillis() < deadline) {
            handleLauncherDialog()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
            }
        }
        assertTrue("Map background has not rendered", device.hasObject(ready))
    }

    fun capture() {
        val comparison = runBlocking { database.backupDao().snapshot() }
        val data = journey()
        stage("07T10:00", data.copy(expenses = data.expenses.take(1), shares = data.shares.take(2))) {
            visible("D-7")
            save("review-01-home")
            visible("일정 편집")
            open(title, "제주 도착")
            save("tc06-upcoming-timeline")
            open("제주 도착", "일정 편집")
            save("tc06-direct-edit")
            device.pressBack()
            visible("제주 도착")
            open("제주 도착 일정 메뉴", "날짜 이동", true)
            open("날짜 이동", "취소")
            open("취소", "일정 편집")
            device.pressBack()
            visible("제주 도착")
            open("제주 도착 일정 메뉴", "복제", true)
            open("복제", "일정 복제")
            save("tc06-copy-draft")
            device.pressBack()
            visible("제주 도착")
            assertTrue(runBlocking { database.backupDao().snapshot().itineraries.size } == 5)
            open("요약 열기", "일정 편집", true)
            visible("준비물 확인")
            visible("예약 자료")
            save("jeju-01-summary")
            open("준비물 확인", "준비 완료 2 / 4")
            visible("휴대폰 충전기")
            save("review-05-checklist")
            device.pressBack()
            visible("여행 요약")
            open("일정·지도 열기", "여행 일정", true)
            open("5/15 토", "동문시장 아침 산책")
            visible("함덕 해변에서 쉬기")
            save("jeju-02-schedule")
            open("지도 보기", "여행 지도", true)
            open("전체", "장소 4 · 지도 핀 4")
            awaitMap()
            save("jeju-03-map")
            attachCapture("jeju-03-map", "제주 여행 지도.png")
            open("보관함 열기", "여행 준비", true)
            open("예약 열기", "함덕 바다 숙소", true)
            visible("예약 2건")
            visible("첨부 열기")
            assertFalse(device.hasObject(By.textContains("PRIVATE-JEJU")) ||
                device.hasObject(By.descContains("PRIVATE-JEJU")))
            save("jeju-04-bookings")
            open("교통", "선택한 유형의 예약이 없습니다")
            visible("예약 0건")
            attachCapture("jeju-02-schedule", "둘째 날 일정.png")
            open("전체", "첨부 2개")
            visible("첨부 선택")
            open("첨부 선택", "첨부파일 선택")
            open("취소", "첨부 2개")
        }
        stage("14T09:00", data.copy(itineraries = data.itineraries.filterNot { it.date == "2027-05-14" })) {
            visible("일정 추가")
            visible("전체 일정")
            assertTrue(!device.hasObject(By.text("오늘 일정 보기")))
            save("tc06-no-schedule-home")
            val original = runBlocking { database.backupDao().snapshot().itineraries }
            open(title, "예약 2건이 있어요. 일정은 아직 없어요.")
            visible("5월 14일 · 금요일")
            visible("+ 일정 추가")
            reveal("예약 보기")
            assertFalse(device.hasObject(By.text("이 날짜에는 일정이 없습니다")))
            save("tc06-bookings-only")
            open("예약 보기", "5월 14일 예약")
            visible("예약 2건")
            device.pressBack()
            visible("예약 2건이 있어요. 일정은 아직 없어요.")
            assertEquals(original.toSet(), runBlocking { database.backupDao().snapshot().itineraries.toSet() })
            open("요약 열기", "다른 날짜 보기", true)
            visible("5월 14일 예약 2건")
            assertTrue(!device.hasObject(By.text("빠른 지출 등록")))
            assertTrue(!device.hasObject(By.text("방문 완료")))
        }
        stage("07T10:00", data) {
            open(title, "제주 도착")
            open("제주 도착 일정 메뉴", "복제", true)
            open("복제", "일정 복제")
            open("새 일정으로 저장", "겹치는 일정")
            save("tc06-copy-overlap")
            val before = runBlocking { database.backupDao().snapshot().itineraries }
            assertTrue(before.size == data.itineraries.size)
            open("그래도 저장", "시간 겹침")
            val after = runBlocking { database.backupDao().snapshot().itineraries }
            assertTrue(after.size == before.size + 1 && after.containsAll(before))
            assertTrue(after.count { it.title == "제주 도착" } == 2)
        }
        verifySavedDateMove(data)
        verifyMidnightWithDraft(data)
        val visits = data.itineraries.mapIndexed { i, row ->
            val time = LocalDateTime.parse(row.date + "T" + row.startTime).atZone(zone).toInstant().toEpochMilli()
            VisitRecordEntity("visit-$i", id, row.id, row.title, time, row.note, time)
        }
        stage("15T18:30", data.copy(visits = visits.take(4))) {
            open(title, "오늘 일정을 모두 방문했어요")
            visible("기록 보기")
            visible("일정 편집")
            assertFalse(device.hasObject(By.text("방문 완료")))
            save("tc06-all-visited")
            open("일정 편집", "동문시장 아침 산책")
        }
        val active = data.copy(visits = visits.take(2))
        val upcoming = active.trips.single().copy(
            id = "jeju-upcoming", title = "부산 바다 여행", city = "부산",
            startDate = "2027-05-29", endDate = "2027-05-31"
        )
        stage("15T08:45", active.copy(trips = active.trips + upcoming)) {
            visible("오늘 일정 보기")
            visible("D-14")
            visible("미등록")
            save("tc05-active-home")
            open(title, "방문 완료")
            visible("동문시장 아침 산책")
            visible("빠른 지출 등록")
            save("tc05-live-summary")
            open("전체 예약 보기", "예약 2건")
            device.pressBack()
            visible("여행 요약")
            open("지도 보기", "여행 지도")
            awaitMap()
            assertTrue(device.wait(Until.hasObject(By.desc("선택 장소 상세")), 5000))
            save("tc05-selected-map")
            checkMapDisclosure(expanded = true)
            device.pressBack()
            visible("여행 요약")
            open("방문 기록 확인", "오늘의 일정")
            visible("Day 2 / 3")
            visible("동문시장 아침 산책")
            reveal("빠른 지출 등록")
            save("jeju-05-live")
            device.pressBack()
            open("방문 완료", "동문시장 아침 산책 방문을 기록했어요.")
            val nextId = data.itineraries.single { it.title == "동문시장 아침 산책" }.id
            val saved = runBlocking { database.backupDao().snapshot().visits }
            assertTrue(saved.size == active.visits.size + 1 && saved.count { it.itineraryItemId == nextId } == 1)
        }
        verifyActiveDay(active)
        val completed = data.copy(
            visits = visits,
            moments = visits.slice(2..3).map { visit ->
                TravelMomentEntity("memo-${visit.id}", id, visit.id, null, visit.note, visit.visitAtUtcMillis)
            }
        )
        stage("17T10:00", completed) {
            open(title, "정산 확인")
            visible("집으로 출발")
            save("tc06-completed-timeline")
            open("집으로 출발 일정 메뉴", "방문 시각 수정", true)
            open("방문 시각 수정", "방문 날짜")
            open("취소", "여행 일정")
            open("5/15 토", "동문시장 아침 산책")
            visible("방문 5/15 09:30")
            open("동문시장 아침 산책 일정 메뉴", "방문 시각 수정", true)
            open("방문 시각 수정", "방문 시각")
            val visitTime = device.wait(Until.findObject(By.clazz("android.widget.EditText").text("09:30")), 5000)
                ?: throw AssertionError("Missing visit time editor")
            visitTime.setText("09:41")
            open("저장", "방문 5/15 09:41")
            val after = runBlocking { database.backupDao().snapshot() }
            val original = completed.visits.single { it.titleSnapshot == "동문시장 아침 산책" }
            val adjusted = original.copy(visitAtUtcMillis = local("15T09:41").toEpochMilli())
            assertEquals((completed.visits - original + adjusted).toSet(), after.visits.toSet())
            assertEquals(completed.itineraries.toSet(), after.itineraries.toSet())
            assertEquals(completed.moments.toSet(), after.moments.toSet())
            save("tc06-visit-time-saved")
            open("요약 열기", "정산 내역 검토", true)
            visible("여행 리포트 보기")
            save("tc05-completed")
            open("경비·정산 열기", "KRW 200,000", true)
            visible("남은 예산")
            visible("KRW 100,000")
            visible("+ 지출 추가")
            save("jeju-06-expenses")
            val add = requireNotNull(device.findObject(By.text("+ 지출 추가"))).visibleBounds
            val stay = requireNotNull(device.findObject(By.text("KRW 120,000"))).visibleBounds
            assertTrue("The next visible price needs space above the add button",
                stay.height() > 0 && stay.bottom + 8 * context.resources.displayMetrics.density <= add.top)
            openSettlement()
            visible("검토 완료로 표시")
            save("jeju-07-settlement")
            open("보관함 열기", "여행 준비", true)
            open("리포트 열기", "여행 결과 요약", true)
            visible("실제 방문: 5건")
            visible("사진·메모 기록: 2건")
            save("jeju-08-report")
        }
        val usd = data.expenses.last().copy(currencyCode = "USD", amountDecimal = "12.50")
        stage("17T10:00", completed.copy(
            expenses = data.expenses.dropLast(1) + usd,
            shares = data.shares.filterNot { it.expenseId == usd.id }
        )) {
            open(title, "여행 일정")
            open("요약 열기", "환율 입력", true)
            save("tc06-review-rate")
            open("환율 입력", "환율·분담 설정")
            device.pressBack()
            visible("여행 요약")
            open("경비·정산 열기", "미환산 USD 12.50 제외 · 환율 입력", true)
            visible("KRW 110,000")
            save("review-07-pending")
            val button = requireNotNull(device.findObject(By.text("+ 지출 추가"))).visibleBounds
            for (label in listOf("USD 12.50", "KRW 30,000", "KRW 120,000")) {
                val bounds = requireNotNull(device.findObject(By.text(label))) { "Missing expense $label" }.visibleBounds
                assertTrue("Expense $label hidden by add action", bounds.height() > 0 && bounds.bottom <= button.top)
            }
            open("USD 12.50", "지출 상세")
            visible("환율·분담")
            visible("편집")
            visible("삭제")
            save("tc05-expense-detail")
            device.pressBack()
            visible("예산·경비")
        }
        val converted = usd.copy(baseCurrencyCode = "KRW", rateToBaseDecimal = "1300",
            rateDate = "2027-05-15", rateSource = "MANUAL")
        stage("17T10:00", completed.copy(
            expenses = data.expenses.dropLast(1) + converted,
            shares = data.shares.filterNot { it.expenseId == converted.id }
        )) {
            open(title, "여행 일정")
            open("경비·정산 열기", "KRW 93,750", true)
            visible("환산 KRW 16,250")
            assertFalse(device.hasObject(By.text("미환산 USD 12.50 제외 · 환율 입력")))
            save("tc05-converted")
        }
        // Reuse the original 2-C fixture for before/after measurements. The
        // four-expense journey above remains independent of this two-item case.
        stage("17T10:00", comparison) {
            open(title, "여행 일정")
            open("11/20 금", "공항 도착")
            visible("+ 일정 추가")
            save("compare-03-schedule")
            open("지도 보기", "장소 1 · 지도 핀 1", true)
            open("11/21 토", "장소 0 · 지도 핀 0")
            open("전체", "장소 1 · 지도 핀 1")
            open("타임라인 보기", "11월 21일 · 토요일", true)
            visible("이 날짜에는 일정이 없습니다")
            open("경비·정산 열기", "KRW 287,500", true)
            visible("미환산 USD 12.50 제외 · 환율 입력")
            visible("+ 지출 추가")
            save("compare-07-expenses")
        }
        captureImprovements(completed)
        verifyHomeSizes(active)
        verifyLargeTextSummary(active)
        captureDarkMode(active)
        if (context.resources.configuration.smallestScreenWidthDp >= 600) {
            verifyExpandedLayout(active)
        }
    }

    private fun verifySavedDateMove(data: TripBackupSnapshot) {
        val original = data.itineraries.single { it.id == "stop-0" }
        val date = "2027-05-16"
        // The moved item sorts after these rows and must be scrolled into view on return.
        val otherRows = (1..16).map { i ->
            val minute = (i - 1) * 3
            original.copy(
                id = "move-fixture-$i", date = date, title = "이동 검증 $i",
                startTime = "08:${minute.toString().padStart(2, '0')}",
                endTime = "08:${(minute + 1).toString().padStart(2, '0')}",
                sortOrder = original.sortOrder + 10 + i
            )
        }
        val fixture = data.itineraries + otherRows
        stage("07T10:00", data.copy(itineraries = fixture)) {
            open(title, original.title)
            open("${original.title} 일정 메뉴", "날짜 이동", true)
            open("날짜 이동", "취소")
            val dayLabel = android.icu.text.DateFormat.getInstanceForSkeleton(
                "yMMMMEEEEd", context.resources.configuration.locales[0]
            ).apply { timeZone = android.icu.util.TimeZone.getTimeZone("UTC") }
                .format(java.util.Date.from(java.time.Instant.parse("${date}T00:00:00Z")))
            navigator.clickVisible(By.textContains(dayLabel), dayLabel)
            open("확인", "일정 날짜 *  $date")
            open("일정 저장", "여행 일정")
            // The app must reveal the row without any test-driven scrolling.
            visible("이동 검증 16")
            visible(original.title)
            val bounds = requireNotNull(device.findObject(By.text(original.title))).visibleBounds
            assertTrue("Moved item must be visible on return", !bounds.isEmpty)
            val after = runBlocking { database.backupDao().snapshot().itineraries }
            val moved = after.single { it.id == original.id }
            assertEquals(original.copy(date = date, sortOrder = moved.sortOrder, updatedAtMillis = moved.updatedAtMillis), moved)
            assertEquals(fixture.filterNot { it.id == original.id }.toSet(), after.filterNot { it.id == original.id }.toSet())
            save("tc06-date-move-saved")
        }
    }

    private fun verifyMidnightWithDraft(data: TripBackupSnapshot) {
        // Move only the injected trip clock. The Android device clock and saved trip stay unchanged.
        val current = java.util.concurrent.atomic.AtomicReference(local("16T23:59"))
        val testClock = object : Clock() {
            override fun getZone() = this@JejuJourneyCapture.zone
            override fun withZone(zone: ZoneId): Clock = Clock.fixed(current.get(), zone)
            override fun instant() = current.get()
        }
        stage("16T23:59", data, clock = testClock) { scenario ->
            visible("오늘 일정 보기")
            open("오늘 일정 보기", "방문 기록 확인")
            open("방문 기록 확인", "오늘의 일정")
            visible("방문 기록 없음")
            val draft = "QA midnight draft"
            val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)
                ?: throw AssertionError("Missing draft field")
            field.setText(draft)
            visible(draft)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            current.set(local("17T00:01"))
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            visible("여행 완료 · 3일")
            visible("작성 중인 방문 메모 · 집으로 출발")
            visible(draft)
            assertFalse(device.hasObject(By.text("오늘의 일정")))
            assertFalse(device.hasObject(By.text("빠른 지출 등록")))
            assertFalse(device.hasObject(By.text("방문 완료")))
            assertTrue(runBlocking { database.backupDao().snapshot().visits.isEmpty() })
            save("tc06-midnight-draft")
        }
    }

    private fun openSettlement() {
        open("동행자 정산 보기", "정산 제안 1건", true)
        val transfer = By.desc("보낼 사람 현지, 받을 사람 민재, 보낼 금액 KRW 50,000")
        assertTrue("Missing grouped transfer direction and amount", device.wait(Until.hasObject(transfer), 5000))
    }

    private fun verifyActiveDay(data: TripBackupSnapshot) {
        // Keep two older reservations and a stop without coordinates.
        val booking = data.bookings.first().copy(
            id = "market-booking", title = "시장 투어 예약", startAtLocal = "2027-05-15T10:00"
        )
        val first = data.itineraries.single { it.title == "동문시장 아침 산책" }
        stage("15T10:30", data.copy(
            bookings = data.bookings + booking,
            places = data.places.map { if (it.id == first.placeId) it.copy(latitude = null, longitude = null) else it }
        )) {
            open(title, "진행 중 · 09:30–11:00")
            visible("장소 상세")
            visible("오늘 예약 1건")
            save("tc05-in-progress")
            open("오늘 예약 1건", "예약 1건")
            visible("5월 15일 예약")
            visible("모든 유형")
            visible("2027.05.15 (토)")
            visible(booking.title)
            assertFalse(device.hasObject(By.text("함덕 바다 숙소")))
            save("tc05-day-bookings")
            open("전체 예약 보기", "예약 3건")
            device.pressBack()
            open("장소 상세", "장소 편집")
            visible("지도에 표시할 위치가 없어요. 일정에는 그대로 사용할 수 있어요.")
            device.pressBack()
            open("방문 기록 확인", "진행 중")
            open("장소 상세", "장소 편집")
            device.pressBack()
            visible("오늘의 일정")
            device.pressBack()
            open("방문 완료", "동문시장 아침 산책 방문을 기록했어요.")
            visible("함덕 해변에서 쉬기")
            val visits = runBlocking { database.backupDao().snapshot().visits }
            assertTrue(visits.size == data.visits.size + 1 && visits.count { it.itineraryItemId == first.id } == 1)
            save("tc05-visit-confirmation")
            open("일정·지도 열기", "여행 일정", true)
            open("5/15 토", first.title)
            open("${first.title} 일정 메뉴", "장소 상세", true)
            open("장소 상세", "장소 편집")
        }
    }

    private fun checkMapDisclosure(expanded: Boolean) {
        fun control(label: String) = By.desc("선택 장소 $label")
        val action = if (expanded) "접기" else "펼치기"
        val opposite = if (expanded) "펼치기" else "접기"
        assertTrue(device.wait(Until.hasObject(control(action)), 8000))
        if (!expanded) {
            awaitMap()
            assertTrue(device.wait(Until.hasObject(control(action)), 5000))
            save("tc05-map-font160")
        }
        fixedAction("선택 장소 $action", "여행 지도", description = true)
        assertTrue(device.wait(Until.hasObject(control(opposite)), 5000))
        fixedAction("선택 장소 닫기", "여행 지도", description = true)
        assertTrue(device.wait(Until.gone(control("닫기")), 5000))
    }

    private fun verifyHomeSizes(data: TripBackupSnapshot) {
        val report = File(folder, "home-summary-metrics.txt")
        val original = data.trips.single()
        for (size in listOf(1, 40, 100)) {
            val samples = List(size - 1) { index ->
                original.copy(id = "sample-$index", title = "목록 여행 $index",
                    startDate = "2027-05-29", endDate = "2027-05-31")
            }
            var start = 0L
            stage("15T08:45", data.copy(trips = data.trips + samples),
                beforeLaunch = { start = SystemClock.elapsedRealtime() }
            ) { scenario ->
                visible("오늘 일정 보기")
                visible("여행 ${size}개")
                visible("2 / 4")
                val ready = SystemClock.elapsedRealtime() - start
                report.appendText("size=$size launch_to_visible_ms=$ready\n")
                if (size > 1) {
                    val durations = mutableListOf<Long>()
                    val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                        durations.add(metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION))
                    }
                    scenario.onActivity {
                        it.window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
                    }
                    try {
                        repeat(4) { navigator.scroll(true) }
                    } finally {
                        scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
                    }
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                    assertTrue(device.hasObject(By.textStartsWith("목록 여행 ")))
                    assertFalse(device.hasObject(By.text(title)))
                    val sorted = durations.filter { it > 0 }.sorted()
                    assertTrue(sorted.isNotEmpty())
                    val p95 = sorted[(sorted.size * 95 - 1) / 100]
                    report.appendText("size=$size scroll_frames=${sorted.size} p95_ns=$p95\n")
                }
            }
        }
    }

    private fun captureDarkMode(data: TripBackupSnapshot) {
        val preferences = tripPreferencesRepository(context)
        try {
            runBlocking { preferences.saveThemeMode(TripThemeMode.Dark) }
            stage("15T08:45", data) {
                open(title, "방문 완료")
                visible("지도 보기")
                save("tc05-live-summary-dark")
                open("경비·정산 열기", "KRW 100,000", true)
                visible("남은 예산")
                save("tc05-expenses-dark")
            }
        } finally {
            // The screenshot suite always starts in light mode.
            runBlocking { preferences.saveThemeMode(TripThemeMode.Light) }
        }
    }

    private fun verifyLargeTextSummary(data: TripBackupSnapshot) {
        device.executeShellCommand("settings put system font_scale 1.6")
        try {
            stage("15T08:45", data) {
                open(title, "방문 완료")
                reveal("지도 보기")
                val visit = requireNotNull(device.findObject(By.text("방문 완료"))).visibleBounds
                val map = requireNotNull(device.findObject(By.text("지도 보기"))).visibleBounds
                assertTrue("Large text actions must remain on separate rows",
                    visit.height() > 0 && map.height() > 0 && visit.bottom <= map.top)
                save("tc05-live-summary-font160")
                open("지도 보기", "여행 지도")
                checkMapDisclosure(expanded = false)
            }
        } finally {
            device.executeShellCommand("settings put system font_scale 1.0")
        }
    }

    private fun verifyExpandedLayout(data: TripBackupSnapshot) {
        device.setOrientationLeft()
        try {
            stage("15T08:45", data) {
                open(title, "여행 요약")
                fixedAction("일정·지도 열기", "여행 일정", description = true)
                visible("여행 지도")
                val summary = requireNotNull(device.findObject(By.desc("요약 열기"))).visibleBounds
                val scheduleTab = requireNotNull(device.findObject(By.desc("일정·지도 열기"))).visibleBounds
                val timeline = requireNotNull(device.findObject(By.text("여행 일정"))).visibleBounds
                val map = requireNotNull(device.findObject(By.text("여행 지도"))).visibleBounds
                assertTrue("Expanded trip navigation must be a left rail",
                    summary.centerY() < scheduleTab.centerY() && scheduleTab.right <= timeline.left)
                assertTrue("Timeline and map must be in separate panes", timeline.centerX() < map.centerX())
                // The screenshot suite requires portrait PNGs. Check the landscape bounds directly.
                assertTrue("Map must not overlap the timeline", timeline.right <= map.left)
                fixedAction("경비·정산 열기", "남은 예산", description = true)
                reveal("KRW 30,000")
                val budget = requireNotNull(device.findObject(By.text("남은 예산"))).visibleBounds
                val expense = requireNotNull(device.findObject(By.text("KRW 30,000"))).visibleBounds
                assertTrue("Budget and expense history must be in separate panes", budget.centerX() < expense.centerX())
            }
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    private fun reveal(label: String) {
        val target = By.text(label)
        repeat(10) {
            if (device.wait(Until.hasObject(target), 900)) return
            navigator.scroll(true)
        }
        visible(label)
    }

    private fun captureImprovements(trip: TripBackupSnapshot) {
        // Travel files are tested with two readable documents and a third reference
        // whose source is missing. Nothing in this exercise reaches a sharing app.
        val secondTrip = trip.trips.single().copy(id = "busan", title = "부산 바다 여행", city = "부산",
            startDate = "2027-07-03", endDate = "2027-07-04")
        stage("17T10:00", trip.copy(trips = trip.trips + secondTrip)) {
            attachCapture("jeju-03-map", "제주 여행 지도.png")
            attachCapture("jeju-02-schedule", "둘째 날 일정.png")
            val missing = FileProvider.getUriForFile(context, context.packageName + ".restoredmedia",
                File(context.filesDir, "restored_media/missing-flight.pdf"))
            runBlocking {
                database.bookingDao().addAttachment(BookingAttachmentEntity(
                    "missing-flight", "flight", missing.toString(), "항공권.pdf", "application/pdf", 2L
                ))
            }
            fixedAction("설정", "화면 모드", true)
            open("로컬 백업·복원", "백업·복원")
            visible("여행 한 건 옮기기")
            save("tc04-01-backup")
            open("여행 데이터만 암호화 백업", "암호화 백업 비밀번호 설정")
            visible("여행 데이터 (.tcb) · 사진·예약 문서 원본 제외")
            fixedAction("취소", "여행 한 건 옮기기")
            open("여행 한 건 옮기기", "파일로 만들 여행")
            visible(secondTrip.title)
            save("tc04-02-trips")
            open(title, "원본 확인")
            visible("원본 3/3개 선택 · 1개 확인 필요")
            visible("파일 만들기")
            save("tc04-03-originals")
            open("원본 제외", "원본 2/3개 포함 · 1개 제외")
            save("tc04-04-excluded")
            fixedAction("파일 만들기", "선택한 원본을 제외할까요?")
            save("tc04-05-exclusion-confirm")
            device.pressBack()
            visible("원본 확인")
            assertTrue(runBlocking { database.backupDao().allBookingAttachments().size == 3 })
        }
        val withPhoto = trip.copy(moments = trip.moments.map {
            if (it.caption == "서우봉 해안 산책로") it.copy(photoUri = captureUri("jeju-03-map").toString()) else it
        })
        stage("17T10:00", withPhoto) {
            open(title, "여행 일정")
            open("경비·정산 열기", "KRW 200,000", true)
            openSettlement()
            fixedAction("검토 완료로 표시", "정산 요약 보기")
            visible("검토 완료 취소")
            open("정산 요약 보기", "정산 요약")
            visible("공유")
            visible("복사")
            assertTrue(device.hasObject(By.textContains("50,000원")))
            assertFalse(device.hasObject(By.textContains("PRIVATE-JEJU")))
            save("tc04-06-share")
            open("닫기", "동행자 정산")
            open("보관함 열기", "여행 준비", true)
            open("여행 기록 열기", "방문·사진 기록", true)
            open("기록 관리: 서우봉 해안 산책로", "메모 수정", true)
            visible("사진 바꾸기")
            visible("사진 연결 해제")
            visible("기록 삭제")
            save("tc04-07-moment-actions")
            open("메모 수정", "기록 메모 수정")
            save("tc04-08-memo")
        }
        stage("15T09:00", trip) {
            attachCapture("jeju-03-map", "제주 여행 지도.png")
            attachCapture("jeju-02-schedule", "둘째 날 일정.png")
            open(title, "여행 요약")
            open("보관함 열기", "여행 준비", true)
            open("예약 열기", "예약 2건", true)
            fixedAction("첨부 확인", "예약 첨부 확인")
            visible("접근 가능 2개 · 확인 필요 0개")
            assertFalse(device.hasObject(By.textContains("PRIVATE-JEJU")))
            save("tc04-09-check-files")
            open("닫기", "예약 2건")
            fixedAction("예약 추가", "예약 정보")
            reveal("PDF·이미지 첨부")
            save("tc04-10-add-file")
        }
        stage("15T09:00", trip) {
            open(title, "여행 요약")
            open("일정·지도 열기", "여행 일정", true)
            open("5/15 토", "동문시장 아침 산책")
            open("지도 보기", "장소 2 · 지도 핀 2", true)
            reveal("동문시장 → 함덕해수욕장")
            assertFalse(device.hasObject(By.text("차량")) || device.hasObject(By.text("경로 조회")))
            save("tc04-11-legs")
        }
    }

    private fun journey(): TripBackupSnapshot {
        fun place(key: String, name: String, area: String, lat: Double, lng: Double) =
            PlaceEntity(key, id, name, area, "", lat, lng, 1L, 1L)
        fun plan(order: Int, day: Int, name: String, start: String, end: String, key: String, note: String) =
            ItineraryItemEntity("stop-$order", id, "2027-05-$day", name, start, end, key, note,
                order == 2, true, order, 1L, 1L)
        fun spend(key: String, amount: Int, date: String, category: String, place: String, payer: String) =
            ExpenseEntity(key, id, amount.toString(), "KRW", "2027-05-${date}:00", category,
                "", place, 1L, 1L, payer)
        val costs = listOf(
            spend("stay", 120000, "14T16:00", "LODGING", "hotel", "min"),
            spend("ride", 40000, "14T10:15", "TRANSPORT", "airport", "hyun"),
            spend("meal", 30000, "15T10:00", "FOOD", "market", "min"),
            spend("ticket", 10000, "15T14:10", "SIGHTSEEING", "beach", "hyun")
        )
        return TripBackupSnapshot(
            trips = listOf(TripEntity(id, title, "2027-05-14", "2027-05-16", "대한민국", "제주",
                zone.id, "KRW", "2박 3일 여행", "동문시장에서 함덕 해변까지", 1L, 1L)),
            places = listOf(
                place("airport", "제주국제공항", "제주시 공항로", 33.5104, 126.4914),
                place("hotel", "함덕 바다 숙소", "제주시 조천읍", 33.5371, 126.6571),
                place("market", "동문시장", "제주시 관덕로", 33.5128, 126.5284),
                place("beach", "함덕해수욕장", "제주시 조천읍", 33.5434, 126.6693)
            ),
            itineraries = listOf(
                plan(0, 14, "제주 도착", "10:00", "10:30", "airport", "렌터카 찾기"),
                plan(1, 14, "숙소 체크인", "16:00", "16:30", "hotel", "바다가 보이는 방"),
                plan(2, 15, "동문시장 아침 산책", "09:30", "11:00", "market", "고기국수와 귤 한 봉지"),
                plan(3, 15, "함덕 해변에서 쉬기", "14:00", "16:00", "beach", "서우봉 해안 산책로"),
                plan(4, 16, "집으로 출발", "15:30", "16:30", "airport", "렌터카 반납")
            ),
            budgets = listOf(TripBudgetEntity(id, "300000", "KRW", 1L)),
            checklist = listOf("신분증", "선크림", "휴대폰 충전기", "여벌 옷").mapIndexed { i, item ->
                ChecklistItemEntity("pack-$i", id, item, i < 2, i, 1L, 1L)
            },
            participants = listOf(TripParticipantEntity("min", id, "민재", 1L, 1L),
                TripParticipantEntity("hyun", id, "현지", 2L, 2L)),
            expenses = costs,
            shares = costs.flatMap { cost ->
                listOf("min", "hyun").map { ExpenseShareEntity(cost.id, it, cost.amountDecimal.toLong() / 2, "KRW") }
            },
            bookings = listOf(
                BookingEntity("flight", id, "FLIGHT", "김포 → 제주 항공권", "2027-05-14T08:50", "PRIVATE-JEJU-1", "", 1L, 1L),
                BookingEntity("lodge", id, "LODGING", "함덕 바다 숙소", "2027-05-14T16:00", "PRIVATE-JEJU-2", "", 1L, 1L)
            )
        )
    }
}
