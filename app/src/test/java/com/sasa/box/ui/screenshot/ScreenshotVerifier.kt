package com.sasa.box.ui.screenshot

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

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
        compare(name, ImageIO.read(baseline), ImageIO.read(rendered), outputDir)
    }

    private fun compare(name: String, expected: BufferedImage, actual: BufferedImage, outputDir: File) {
        assertEquals("截图尺寸不一致：$name", expected.width to expected.height, actual.width to actual.height)
        val width = expected.width
        val height = expected.height
        val expectedPixels = IntArray(width * height)
        val actualPixels = IntArray(width * height)
        expected.getRGB(0, 0, width, height, expectedPixels, 0, width)
        actual.getRGB(0, 0, width, height, actualPixels, 0, width)
        var diff = 0
        val diffImage = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (i in expectedPixels.indices) {
            if (expectedPixels[i] != actualPixels[i]) {
                diff++
                diffImage.setRGB(i % width, i / width, 0xFFFF0000.toInt())
            } else {
                diffImage.setRGB(i % width, i / width, expectedPixels[i])
            }
        }
        if (diff > 0) {
            ImageIO.write(diffImage, "png", File(outputDir, "$name.diff.png"))
            fail("截图与基线不一致：$name（$diff / ${width * height} 像素不同，差异图见 ${File(outputDir, "$name.diff.png").absolutePath}）")
        }
    }
}
