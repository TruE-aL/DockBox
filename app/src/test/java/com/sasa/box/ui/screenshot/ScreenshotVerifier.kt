package com.sasa.box.ui.screenshot

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import java.io.File
import java.io.FileOutputStream

/** 截图基线：渲染到 build/outputs/screenshots，默认与 src/test/resources/screenshots 基线逐像素比较。 */
internal object ScreenshotVerifier {

    @OptIn(ExperimentalRoborazziApi::class)
    fun verify(name: String, composeRule: ComposeTestRule) {
        val outputDir = File(System.getProperty("screenshots.outputDir") ?: "build/outputs/screenshots")
        val baselineDir = File(System.getProperty("screenshots.baselineDir") ?: "src/test/resources/screenshots")
        outputDir.mkdirs()
        val rendered = File(outputDir, "$name.png")
        if (rendered.exists()) rendered.delete()
        composeRule.onRoot().captureRoboImage(
            file = rendered,
            roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record),
        )
        check(rendered.isFile) { "截图生成失败：${rendered.absolutePath}" }

        val baseline = File(baselineDir, "$name.png")
        if (System.getProperty("screenshots.record") == "true") {
            baseline.parentFile?.mkdirs()
            rendered.copyTo(baseline, overwrite = true)
            return
        }
        if (!baseline.isFile) {
            fail("缺少截图基线 $name：请用 -Pscreenshots.record=true 生成并提交基线；本次渲染输出 ${rendered.absolutePath}")
            return
        }
        val expected = BitmapFactory.decodeFile(baseline.absolutePath)
        val actual = BitmapFactory.decodeFile(rendered.absolutePath)
        if (expected == null || actual == null) {
            fail("无法读取截图 PNG：$name")
            return
        }
        compare(name, expected, actual, outputDir)
    }

    private fun compare(name: String, expected: Bitmap, actual: Bitmap, outputDir: File) {
        assertEquals("截图尺寸不一致：$name", expected.width to expected.height, actual.width to actual.height)
        val width = expected.width
        val height = expected.height
        val expectedPixels = IntArray(width * height)
        val actualPixels = IntArray(width * height)
        expected.getPixels(expectedPixels, 0, width, 0, 0, width, height)
        actual.getPixels(actualPixels, 0, width, 0, 0, width, height)
        var diff = 0
        val diffPixels = IntArray(width * height)
        for (i in expectedPixels.indices) {
            if (expectedPixels[i] != actualPixels[i]) {
                diff++
                diffPixels[i] = 0xFFFF0000.toInt()
            } else {
                diffPixels[i] = expectedPixels[i]
            }
        }
        if (diff > 0) {
            val diffImage = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            diffImage.setPixels(diffPixels, 0, width, 0, 0, width, height)
            val diffFile = File(outputDir, "$name.diff.png")
            FileOutputStream(diffFile).use { diffImage.compress(Bitmap.CompressFormat.PNG, 100, it) }
            fail("截图与基线不一致：$name（$diff / ${width * height} 像素不同，差异图见 ${diffFile.absolutePath}）")
        }
    }
}
