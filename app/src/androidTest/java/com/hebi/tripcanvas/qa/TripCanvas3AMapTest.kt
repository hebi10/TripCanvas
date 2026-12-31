package com.hebi.tripcanvas.qa

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import org.maplibre.android.maps.MapView
import org.maplibre.android.geometry.LatLng
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hebi.tripcanvas.MainActivity
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.PlaceEntity
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripDatabase
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.data.tripPreferencesRepository
import com.hebi.tripcanvas.designsystem.responsive.TripWindowWidth
import com.hebi.tripcanvas.designsystem.responsive.classifyWindowWidth
import com.hebi.tripcanvas.designsystem.theme.TripThemeMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TripCanvas3AMapTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val device: UiDevice = UiDevice.getInstance(instrumentation)
    private val navigator = QaUiNavigator(device)

    @Test
    fun mapSavedPlaceAndItineraryNavigationUseRealScreens() {
        val db = TripDatabase.get(context)
        device.executeShellCommand("settings put system font_scale 1.0")
        var stage = "seed-storage"
        try {
            val fixture = TripBackupSnapshot(
                trips = listOf(
                    TripEntity(
                        "qa3a", "제주 장소 여행", "2026-11-10", "2026-11-12",
                        "대한민국", "제주", "Asia/Seoul", "KRW",
                        "", "가고 싶은 장소와 일정을 정리", 1L, 1L
                    )
                ),
                places = listOf(
                    PlaceEntity(
                        "qa3a-place", "qa3a", "제주국제공항", "제주시 공항로 2", "",
                        33.5104, 126.4914, 1L, 1L,
                        "Photon/OSM", "N:6789", 1_000L
                    ),
                    PlaceEntity(
                        "qa3a-no-coord", "qa3a", "좌표 없는 장소", "", "",
                        null, null, 1L, 1L
                    ),
                    PlaceEntity(
                        "qa3a-alternate", "qa3a", "제주도청", "제주시 문연로 6", "",
                        33.4888, 126.4975, 1L, 1L
                    )
                ),
                itineraries = listOf(
                    ItineraryItemEntity(
                        "qa3a-item", "qa3a", "2026-11-11", "공항 도착",
                        "10:00", "10:30", "qa3a-place", "", false,
                        true, 0, 1L, 1L
                    )
                ),
                expenses = emptyList(), budgets = emptyList(), checklist = emptyList()
            )
            runBlocking {
                tripPreferencesRepository(context).completeOnboarding()
                tripPreferencesRepository(context).saveThemeMode(TripThemeMode.Light)
                db.backupDao().replaceAll(fixture)
                val stored = db.backupDao().tripSnapshot("qa3a")
                assertTrue("Trip did not persist", stored.trips == fixture.trips)
                assertTrue("Place seeds differ", stored.places.toSet() == fixture.places.toSet())
                assertTrue("Itinerary seed differs", stored.itineraries == fixture.itineraries)
            }
            stage = "home-list"
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                dismissLauncherAnr()
                val visible = device.wait(Until.hasObject(By.text("제주 장소 여행")), 20_000)
                assertTrue("Saved trip missing from home list", visible)
                capture("01-home-light")
                stage = "trip-workspace"
                click("제주 장소 여행")
                awaitText("여행 일정")
                click("요약 열기")
                awaitText("여행 요약")
                capture("02-workspace-light")
                click("일정·지도 열기")
                awaitText("여행 일정")
                awaitText("11/11 수")
                val split = device.hasObject(By.text("여행 지도"))
                if (!split) {
                    navigator.clickVisible(By.desc("지도 보기"), "지도 보기", "여행 지도")
                }
                click("전체")
                awaitText("여행 지도")
                stage = "map-pins"
                awaitRenderedMapPins(scenario)
                stage = "map-interactions"
                assertOverviewPinsInsideMap(
                    scenario,
                    listOf(LatLng(33.5104, 126.4914), LatLng(33.4888, 126.4975))
                )
                capture("03-initial-map-light")
                recordInitialMapRenderStatus()
                capture("03-map-all-light")
                click("지도 정보")
                awaitText("OpenStreetMap 저작권 및 라이선스")
                click("닫기")
                val widthDp = (device.displayWidth / context.resources.displayMetrics.density).toInt()
                if (split) {
                    val timeline = device.wait(Until.findObject(By.text("여행 일정")), 5000)
                        ?: throw AssertionError("나란히 표시되는 여행 일정 제목이 없습니다.")
                    val map = device.wait(Until.findObject(By.text("여행 지도")), 5000)
                        ?: throw AssertionError("나란히 표시되는 여행 지도 제목이 없습니다.")
                    assertTrue("타임라인은 지도 왼쪽에 표시되어야 합니다.",
                        timeline.visibleBounds.right <= map.visibleBounds.left)
                } else if (classifyWindowWidth(widthDp) != TripWindowWidth.Compact) {
                    val listHeader = device.wait(
                        Until.findObject(By.text("장소 3개")), 5000
                    ) ?: throw AssertionError("태블릿 장소 패널 헤더를 찾지 못했습니다.")
                    val mapBounds = Rect()
                    scenario.onActivity { activity ->
                        val mapView = findMapView(activity.window.decorView)
                            ?: throw AssertionError("태블릿 MapLibre 패널이 없습니다.")
                        assertTrue("태블릿 지도가 보이지 않습니다.", mapView.getGlobalVisibleRect(mapBounds))
                    }
                    assertTrue(
                        "태블릿 장소 목록이 지도 오른쪽에 표시되지 않았습니다.",
                        listHeader.visibleBounds.left >= mapBounds.right - 12
                    )
                    device.findObject(By.text("이동 구간"))?.let { heading ->
                        assertTrue(
                            "경로 비교가 지도 또는 장소 패널을 가립니다.",
                            heading.visibleBounds.top >= maxOf(mapBounds.bottom, listHeader.visibleBounds.bottom)
                        )
                    }
                    capture("03a-tablet-two-pane-map-and-list")
                }
                click("11/11 수")
                awaitText("장소 1 · 지도 핀 1")
                SystemClock.sleep(1000)
                val pinTap = AtomicReference<Pair<Int, Int>?>(null)
                val pinBounds = Rect()
                val pinReady = CountDownLatch(1)
                scenario.onActivity { activity ->
                    val mapView = findMapView(activity.window.decorView)
                        ?: throw AssertionError("MapLibre view missing from 3-A map screen")
                    assertTrue("MapLibre map is not visible", mapView.getGlobalVisibleRect(pinBounds))
                    val location = IntArray(2)
                    mapView.getLocationOnScreen(location)
                    mapView.getMapAsync { map ->
                        val screenPoint = map.projection.toScreenLocation(
                            LatLng(33.5104, 126.4914)
                        )
                        pinTap.set(
                            (location[0] + screenPoint.x.toInt()) to
                                (location[1] + screenPoint.y.toInt())
                        )
                        pinReady.countDown()
                    }
                }
                assertTrue("MapLibre pin projection timed out", pinReady.await(5, TimeUnit.SECONDS))
                val (tapX, tapY) = requireNotNull(pinTap.get())
                File(evidenceDir(), "03a-pin-tap-geometry.txt").writeText(
                    "Visible map: $pinBounds\nTap: $tapX,$tapY\n" +
                        "Actual pin coordinate: 33.5104,126.4914\n"
                )
                assertTrue("MapLibre airport pin is outside the visible map", pinBounds.contains(tapX, tapY))
                device.click(tapX, tapY)
                awaitText("지도 선택 · 제주국제공항")
                capture("04a-pin-tap-selected")
                click("일정 편집")
                awaitText("일정 제목 *")
                device.pressBack()
                awaitText("지도 선택 · 제주국제공항")
                click("선택 장소 상세")
                awaitText("공급자: Photon/OSM")
                capture("04a-pin-tap-detail")
                device.pressBack()
                awaitText("여행 지도")
                awaitText("확정 · 일정 1개")
                awaitText("장소 1개")
                awaitText("제주국제공항")
                capture("04-map-date-filter")
                selectMapPlaceFromList("제주국제공항")
                awaitText("지도 선택 · 제주국제공항")
                capture("04b-map-focus-from-place-list")
                click("선택 장소 상세")
                awaitText("공급자: Photon/OSM")
                capture("05-place-detail")
                click("일정 편집")
                awaitText("일정 제목 *")
                capture("06-linked-schedule")
                device.pressBack()
                awaitText("장소 상세")
                device.pressBack()
                awaitText("여행 지도")
                click("전체")
                awaitText("장소 3 · 지도 핀 2")
                awaitText("위치 미지정 1곳")
                click("위치 미지정 1곳")
                assertTrue(device.wait(Until.hasObject(By.text("좌표 없는 장소")), 5000))
                awaitText("장소 3개")
                awaitText("좌표 없음 · 지도 핀 제외")
                capture("06a-map-places-without-coordinates")
                selectMapPlaceFromList("제주도청")
                assertMapCentered(scenario, 33.4888, 126.4975)
                awaitText("지도 선택 · 제주도청")
                capture("06b-map-second-place-camera-focused")
                val previousMap = AtomicReference<MapView?>(null)
                val previousStyle = AtomicReference<org.maplibre.android.maps.Style?>(null)
                val styleReady = CountDownLatch(1)
                scenario.onActivity { activity ->
                    val view = findMapView(activity.window.decorView)
                        ?: throw AssertionError("지도 다시 불러오기 전 지도 인스턴스가 필요합니다.")
                    previousMap.set(view)
                    view.getMapAsync { map ->
                        previousStyle.set(map.style)
                        styleReady.countDown()
                    }
                }
                assertTrue("재조회 전 지도 스타일이 필요합니다.",
                    styleReady.await(5, TimeUnit.SECONDS) && previousStyle.get() != null)
                click("지도 다시 불러오기")
                // Wait for the replacement style and actual rebuilt pin layers,
                // without scrolling across the renderer or reselecting the place.
                var styleRebuilt = false
                for (attempt in 0 until 30) {
                    val latch = CountDownLatch(1)
                    val loaded = AtomicReference(false)
                    scenario.onActivity { activity ->
                        val view = findMapView(activity.window.decorView)
                        assertTrue("재조회 중 기존 지도 뷰를 유지해야 합니다.", view === previousMap.get())
                        requireNotNull(view).getMapAsync { map ->
                            val style = map.style
                            loaded.set(style != null && style !== previousStyle.get() &&
                                style.getSource("tripcanvas-place-source") != null &&
                                style.getLayer("tripcanvas-place-selected") != null)
                            latch.countDown()
                        }
                    }
                    if (latch.await(3, TimeUnit.SECONDS) && loaded.get()) {
                        styleRebuilt = true
                        break
                    }
                    SystemClock.sleep(500)
                }
                assertTrue("지도 스타일 재조회 및 실제 선택 핀 레이어 재구성 실패", styleRebuilt)
                // Text discovery can scroll through the interactive map and pan the camera.
                assertMapCentered(scenario, 33.4888, 126.4975)
                capture("06c-map-reload-keeps-selected-place")
                awaitText("장소 3 · 지도 핀 2")
                awaitText("지도 선택 · 제주도청")
                click("외부 장소 검색")
                awaitText("검색어")
                capture("07-external-search-input")
                device.pressBack()
                awaitText("여행 지도")
                device.pressBack()
                awaitText("여행 요약")

                runBlocking {
                    tripPreferencesRepository(context).saveThemeMode(TripThemeMode.Dark)
                }
                awaitText("일정·지도 열기")
                click("일정·지도 열기")
                awaitText("여행 지도")
                capture("08-map-dark")
                device.executeShellCommand("settings put system font_scale 1.6")
                SystemClock.sleep(2000)
                capture("09-map-font160")
                awaitText("이동 구간")
                awaitText("날짜 선택")
                assertTrue(!device.hasObject(By.text("도보")) && !device.hasObject(By.text("경로 조회")))
                capture("10-route-compare-dark-font160")
                click("날짜 선택")
                click("11/11 수")
                awaitText("장소 1 · 지도 핀 1")
                awaitText("일정에 장소를 두 곳 이상 연결하면 이동 순서가 표시됩니다.")
                assertTrue(!device.hasObject(By.text("차량")) && !device.hasObject(By.text("경로 조회")))
                capture("11-route-single-stop-dark-font160")
            }
        } catch (failure: Throwable) {
            runCatching {
                val dir = evidenceDir()
                val state = when {
                    device.hasObject(By.text("여행 목록을 불러오는 중")) -> "loading"
                    device.hasObject(By.text("여행 목록을 불러오지 못했습니다")) -> "load-error"
                    device.hasObject(By.text("제주 장소 여행")) -> "trip-visible"
                    else -> "not-visible"
                }
                File(dir, "99-stage.txt").writeText(
                    "stage=$stage\npackage=${device.currentPackageName}\nhome=$state\n" +
                        "mapLoading=${device.hasObject(By.textStartsWith("지도를 불러오는 중"))}\n"
                )
                device.takeScreenshot(File(dir, "99-stage.png"))
                device.dumpWindowHierarchy(File(dir, "99-stage.xml"))
            }.onFailure { failure.addSuppressed(it) }
            throw AssertionError("3-A failed at $stage", failure)
        } finally {
            device.executeShellCommand("settings put system font_scale 1.0")
        }
    }

    private fun recordInitialMapRenderStatus() {
        // The style and the pin source can exist before the background has rendered.
        // Do not label a network-dependent screenshot as fully rendered without the UI signal.
        val ready = By.desc("지도 렌더링 완료 · OpenFreeMap · OpenStreetMap")
        val delayed = By.textStartsWith("지도 로딩이 지연되고 있습니다.")
        val failed = By.textStartsWith("지도를 불러오지 못했습니다.")
        val loading = By.textStartsWith("지도를 불러오는 중입니다.")
        val state = when {
            device.wait(Until.hasObject(ready), 20_000) -> "renderer-ready"
            device.hasObject(delayed) -> "render-delayed"
            device.hasObject(failed) -> "load-failed"
            device.hasObject(loading) -> "still-loading"
            else -> "status-not-visible"
        }
        File(evidenceDir(), "03-initial-map-render-status.txt").writeText(
            "state=$state\n" +
                "ready requires a non-pin tile parse and a fully rendered configured viewport; visual tile content must be checked in the PNG.\n"
        )
        if (state == "still-loading") {
            capture("99-map-initial-render-timeout")
            throw AssertionError("Initial map loading must report a delay or failure after timeout")
        }
    }

    private fun awaitRenderedMapPins(scenario: ActivityScenario<MainActivity>) {
        repeat(30) {
            val loaded = AtomicReference(false)
            val latch = CountDownLatch(1)
            scenario.onActivity { activity ->
                val view = findMapView(activity.window.decorView)
                if (view == null) {
                    latch.countDown()
                } else {
                    view.getMapAsync { map ->
                        loaded.set(
                            map.style?.getSource("tripcanvas-place-source") != null &&
                                map.style?.getLayer("tripcanvas-place-confirmed") != null
                        )
                        latch.countDown()
                    }
                }
            }
            latch.await(3, TimeUnit.SECONDS)
            if (loaded.get()) {
                SystemClock.sleep(500)
                return
            }
            SystemClock.sleep(500)
        }
        capture("99-map-pin-layer-not-ready")
        throw AssertionError("MapLibre style and actual place-pin layer did not become ready")
    }

    private fun assertOverviewPinsInsideMap(
        scenario: ActivityScenario<MainActivity>,
        positions: List<LatLng>
    ) {
        var lastGeometry = "Map view unavailable"
        repeat(20) {
            val geometry = AtomicReference<String?>(null)
            val inside = AtomicReference(false)
            val latch = CountDownLatch(1)
            scenario.onActivity { activity ->
                val view = findMapView(activity.window.decorView)
                val visible = Rect()
                if (view == null || !view.getGlobalVisibleRect(visible)) {
                    latch.countDown()
                } else {
                    val safe = Rect(visible)
                    val margin = (32 * view.resources.displayMetrics.density).toInt()
                    safe.inset(margin, margin)
                    val location = IntArray(2)
                    view.getLocationOnScreen(location)
                    view.getMapAsync { map ->
                        val points = positions.map { coordinate ->
                            val projected = map.projection.toScreenLocation(coordinate)
                            (location[0] + projected.x.toInt()) to
                                (location[1] + projected.y.toInt())
                        }
                        geometry.set("Visible map: $visible\nSafe map: $safe\nPins: $points")
                        inside.set(!safe.isEmpty && points.all { (x, y) -> safe.contains(x, y) })
                        latch.countDown()
                    }
                }
            }
            assertTrue("MapLibre overview projection timed out", latch.await(5, TimeUnit.SECONDS))
            lastGeometry = geometry.get() ?: lastGeometry
            if (inside.get()) {
                File(evidenceDir(), "03-overview-pin-geometry.txt").writeText(lastGeometry)
                return
            }
            SystemClock.sleep(250)
        }
        File(evidenceDir(), "03-overview-pin-geometry.txt").writeText(lastGeometry)
        capture("99-map-overview-pins-outside-safe-bounds")
        throw AssertionError("Overview map pins must fit inside the visible map with a safe margin: $lastGeometry")
    }

    private fun assertMapCentered(
        scenario: ActivityScenario<MainActivity>,
        expectedLatitude: Double,
        expectedLongitude: Double
    ) {
        var lastCenter: LatLng? = null
        repeat(16) {
            val latch = CountDownLatch(1)
            val center = AtomicReference<LatLng?>(null)
            scenario.onActivity { activity ->
                val view = findMapView(activity.window.decorView)
                    ?: throw AssertionError("MapLibre map view is missing")
                view.getMapAsync { map ->
                    center.set(map.cameraPosition.target)
                    latch.countDown()
                }
            }
            assertTrue("MapLibre camera callback timed out", latch.await(5, TimeUnit.SECONDS))
            val target = center.get()
            lastCenter = target
            if (target != null &&
                abs(target.latitude - expectedLatitude) < 0.005 &&
                abs(target.longitude - expectedLongitude) < 0.005
            ) return
            SystemClock.sleep(200)
        }
        File(evidenceDir(), "99-map-camera-center.txt").writeText(
            "Expected: $expectedLatitude,$expectedLongitude\nActual: $lastCenter\n"
        )
        capture("99-map-camera-focus-failure")
        runCatching {
            device.dumpWindowHierarchy(File(evidenceDir(), "99-map-camera-focus-hierarchy.xml"))
        }
        throw AssertionError("MapLibre camera did not focus the selected saved place; actual=$lastCenter")
    }

    private fun findMapView(root: View): MapView? {
        if (root is MapView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val result = findMapView(root.getChildAt(i))
                if (result != null) return result
            }
        }
        return null
    }

    private fun dismissLauncherAnr() {
        val error = device.findObject(By.textContains("isn't responding"))
            ?: device.findObject(By.textContains("응답하지"))
            ?: return
        val close = device.findObject(By.text("Close app"))
            ?: device.findObject(By.text("앱 닫기"))
        if (close != null) close.click() else device.pressBack()
        device.waitForIdle()
        SystemClock.sleep(500)
    }

    private fun scrollPage(direction: Direction): Boolean {
        val node = device.findObject(By.scrollable(true)) ?: return false
        return try {
            node.scroll(direction, 0.55f)
            device.waitForIdle()
            true
        } catch (_: StaleObjectException) {
            true
        }
    }

    private fun selectMapPlaceFromList(placeName: String) {
        val options = listOf(
            "지도에서 선택: $placeName",
            "지도 선택됨: $placeName"
        )
        repeat(16) { step ->
            dismissLauncherAnr()
            for (label in options) {
                if (device.hasObject(By.text(label))) {
                    navigator.clickVisible(By.text(label), label)
                    return
                }
            }
            scrollPage(if (step < 8) Direction.DOWN else Direction.UP)
        }
        val dir = evidenceDir()
        device.takeScreenshot(File(dir, "99-selection-failure.png"))
        runCatching { device.dumpWindowHierarchy(File(dir, "99-selection-hierarchy.xml")) }
        throw AssertionError("장소 목록에서 선택 버튼을 찾지 못했습니다: $placeName")
    }

    private fun awaitText(text: String) {
        dismissLauncherAnr()
        if (device.wait(Until.hasObject(uiSelector(text)), 8000)) return
        repeat(6) {
            dismissLauncherAnr()
            if (!scrollPage(Direction.DOWN)) return@repeat
            if (device.wait(Until.hasObject(uiSelector(text)), 1200)) return
        }
        repeat(7) {
            dismissLauncherAnr()
            if (!scrollPage(Direction.UP)) return@repeat
            if (device.wait(Until.hasObject(uiSelector(text)), 1200)) return
        }
        val dir = evidenceDir()
        device.takeScreenshot(File(dir, "99-failure.png"))
        device.dumpWindowHierarchy(File(dir, "99-hierarchy.xml"))
        throw AssertionError("Expected UI text missing: $text")
    }

    private fun uiSelector(text: String) = when {
        text.endsWith(" 열기") || text.startsWith("지도 선택 · ") -> By.desc(text)
        text in setOf("저장 장소 관리", "지도 정보", "지도 다시 불러오기", "선택 장소 상세") -> By.desc(text)
        else -> By.text(text)
    }

    private fun click(text: String) {
        awaitText(text)
        try {
            navigator.clickVisible(uiSelector(text), text)
        } catch (failure: AssertionError) {
            val dir = evidenceDir()
            device.takeScreenshot(File(dir, "99-click-failure.png"))
            runCatching { device.dumpWindowHierarchy(File(dir, "99-click-hierarchy.xml")) }
            throw failure
        }
    }

    private fun evidenceDir(): File =
        File(context.getExternalFilesDir(null), "qa3a").also {
            assertTrue(it.exists() || it.mkdirs())
        }

    private fun capture(name: String) {
        device.waitForIdle()
        SystemClock.sleep(400)
        assertTrue(device.takeScreenshot(File(evidenceDir(), "$name.png")))
    }
}
