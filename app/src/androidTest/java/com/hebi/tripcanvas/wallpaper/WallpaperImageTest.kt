package com.hebi.tripcanvas.wallpaper

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private val sampleWallpaper = WallpaperImageSpec(
    heading = "2026년 11월 30일",
    tripTitle = "서울 · 東京",
    lines = listOf(
        WallpaperImageLine("博物館を見学します。", "박물관을 둘러봅니다.", Locale.JAPANESE),
        WallpaperImageLine("جولة في المتحف", "18:45")
    ),
    dark = false
)

internal fun assertWallpaperImageSafeArea() {
    val bitmap = checkNotNull(WallpaperImage.render(sampleWallpaper))
    try {
        assertEquals(1080, bitmap.width)
        assertEquals(2400, bitmap.height)
        val background = bitmap.getPixel(0, 0)
        val row = IntArray(bitmap.width)
        var contentRows = 0
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
            if (row.any { it != background }) {
                assertTrue("Unexpected text outside the safe area at y=$y", y in 744 until 2016)
                contentRows++
            }
        }
        assertTrue("Expected rendered text in the safe area", contentRows > 0)
    } finally {
        bitmap.recycle()
    }
}

internal fun assertWallpaperImageRejectsOverflow() {
    val overlongTitle = sampleWallpaper.copy(tripTitle = "旅".repeat(900))
    val overfullSchedule = sampleWallpaper.copy(lines = List(35) { WallpaperImageLine("博物館") })
    for (oversized in listOf(overlongTitle, overfullSchedule)) {
        assertNull(WallpaperImage.render(oversized, scale = 0.4f))
        assertNull(WallpaperImage.render(oversized))
    }
}

@RunWith(AndroidJUnit4::class)
class WallpaperImageTest {
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun galleryPublishesReadablePngWithGenericName() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resolver = context.contentResolver
        val bitmap = checkNotNull(WallpaperImage.render(sampleWallpaper))
        try {
            val uri = WallpaperImageStore.saveToGallery(context, bitmap)
            try {
                val columns = arrayOf(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.IS_PENDING
                )
                checkNotNull(resolver.query(uri, columns, null, null, null)).use { row ->
                    assertTrue(row.moveToFirst())
                    val displayName = row.getString(0)
                    assertTrue(displayName.matches(Regex("TripCanvas-Wallpaper-[0-9a-f-]{36}[.]png")))
                    assertEquals(0, row.getInt(1))
                }
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                checkNotNull(resolver.openInputStream(uri)).use {
                    BitmapFactory.decodeStream(it, null, options)
                }
                assertEquals("image/png", options.outMimeType)
                assertEquals(1080, options.outWidth)
                assertEquals(2400, options.outHeight)
            } finally {
                resolver.delete(uri, null, null)
            }
        } finally {
            bitmap.recycle()
        }
    }
}
