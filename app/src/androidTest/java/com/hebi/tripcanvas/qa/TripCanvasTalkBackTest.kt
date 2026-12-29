package com.hebi.tripcanvas.qa

import android.app.UiAutomation
import android.content.ComponentName
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.hebi.tripcanvas.MainActivity
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.TripBackupSnapshot
import com.hebi.tripcanvas.data.local.TripDatabase
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.data.tripPreferencesRepository
import com.hebi.tripcanvas.designsystem.theme.TripThemeMode
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Run on an isolated Test Lab device with Android Accessibility Suite installed. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class TripCanvasTalkBackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun opensTodayAndEditsScheduleWithTalkBackEnabled() {
        val manager = requireNotNull(context.getSystemService(AccessibilityManager::class.java))
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val talkBack = manager.installedAccessibilityServiceList
            .map { it.resolveInfo.serviceInfo }
            .firstOrNull { it.packageName == "com.google.android.marvin.talkback" &&
                it.name.endsWith(".TalkBackService") }
            ?.let { ComponentName(it.packageName, it.name).flattenToString() }
            ?: throw AssertionError("Android Accessibility Suite TalkBack is unavailable on this device")
        val servicesKey = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val enabledKey = Settings.Secure.ACCESSIBILITY_ENABLED
        val originalServices = Settings.Secure.getString(context.contentResolver, servicesKey)
        val originalEnabled = Settings.Secure.getString(context.contentResolver, enabledKey)
        val activeServices = originalServices.orEmpty().split(":").filter(String::isNotBlank)
        val withTalkBack = (activeServices + talkBack).distinct().joinToString(":")
        seedActiveTrip()
        try {
            setSecure(automation, servicesKey, withTalkBack)
            setSecure(automation, enabledKey, "1")
            await("TalkBack touch exploration") {
                manager.isTouchExplorationEnabled && manager.getEnabledAccessibilityServiceList(-1)
                    .any {
                        val info = it.resolveInfo.serviceInfo
                        ComponentName(info.packageName, info.name).flattenToString() == talkBack
                    }
            }
            android.util.Log.i("TripCanvasTalkBackQA", "TalkBack enabled and touch exploration active")
            ActivityScenario.launch(MainActivity::class.java).use {
                focusAndClick(automation, "오늘 일정 보기")
                requireNode(automation, "여행 요약")
                requireNode(automation, "방문 완료")
                focusAndClick(automation, "일정·지도 열기")
                requireNode(automation, "여행 일정")
                focusAndClick(automation, "박물관 둘러보기")
                requireNode(automation, "일정 편집")
                assertTrue("TalkBack should still be active", manager.isTouchExplorationEnabled)
                android.util.Log.i("TripCanvasTalkBackQA", "Accessibility focus and click verified on home, tab and schedule")
            }
        } finally {
            setSecure(automation, servicesKey, originalServices)
            setSecure(automation, enabledKey, originalEnabled)
        }
    }

    private fun seedActiveTrip() {
        val zone = ZoneId.of("Asia/Seoul")
        val day = LocalDate.now(zone).toString()
        runBlocking {
            tripPreferencesRepository(context).completeOnboarding()
            tripPreferencesRepository(context).saveThemeMode(TripThemeMode.Light)
            TripDatabase.get(context).backupDao().replaceAll(
                TripBackupSnapshot(
                    trips = listOf(TripEntity(
                        "talkback-qa", "접근성 검증용 여행", day, day, "", "", zone.id, "KRW", "", "", 1L, 1L
                    )),
                    places = emptyList(),
                    itineraries = listOf(ItineraryItemEntity(
                        "talkback-qa-stop", "talkback-qa", day, "박물관 둘러보기",
                        null, null, null, "", false, true, 0, 1L, 1L
                    )),
                    expenses = emptyList(),
                    budgets = emptyList(),
                    checklist = emptyList()
                )
            )
        }
    }

    private fun focusAndClick(automation: UiAutomation, label: String) {
        val readable = requireNode(automation, label)
        val action = generateSequence(readable) { it.parent }.firstOrNull { it.isClickable }
            ?: throw AssertionError("No accessible action for $label")
        if (!action.isAccessibilityFocused) {
            assertTrue("Could not focus $label", action.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))
        }
        assertTrue("Could not activate $label", action.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun requireNode(automation: UiAutomation, label: String): AccessibilityNodeInfo {
        var match: AccessibilityNodeInfo? = null
        await(label) {
            val root = automation.rootInActiveWindow ?: return@await false
            if (root.packageName?.toString() != context.packageName) return@await false
            match = findNode(root, label)
            match != null
        }
        return requireNotNull(match)
    }

    private fun findNode(node: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? {
        if (node.isVisibleToUser && (node.text?.toString() == label || node.contentDescription?.toString() == label)) {
            return node
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val match = findNode(child, label)
            if (match != null) return match
        }
        return null
    }

    private fun await(description: String, ready: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000L
        do {
            if (ready()) return
            SystemClock.sleep(200)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Missing $description")
    }

    private fun setSecure(automation: UiAutomation, key: String, value: String?) {
        require(value == null || value.matches(Regex("[A-Za-z0-9_./:-]*")))
        val expected = value?.takeIf(String::isNotEmpty)
        // UiAutomation starts the executable directly, so shell quotes would become part of the value.
        val command = if (expected == null) "settings delete secure $key"
            else "settings put secure $key $expected"
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { stream ->
            stream.bufferedReader().readText()
        }
        await("secure setting $key") {
            Settings.Secure.getString(context.contentResolver, key)?.takeIf(String::isNotEmpty) == expected
        }
    }
}
