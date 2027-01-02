package com.sasa.box.ui.screenshot

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 平板形态截图：同一组 8 屏 × 3 外观，1280×800dp 宽屏。 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w1280dp-h800dp-mdpi")
class AppScreenshotTabletTest : AppScreenshotTest() {
    override val form: String = "tablet"
}
