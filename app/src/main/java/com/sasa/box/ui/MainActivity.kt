package com.sasa.box.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sasa.box.ui.theme.SasaBoxTheme
import com.sasa.box.ui.theme.UiSettings

/**
 * DockBox 唯一入口。
 *
 * 只保留一个 Activity：所有模块内容都在 Compose 内部切换。
 * 这是从 AVBox 的 11 个 Activity 简化为单 Activity 的关键决策 ——
 * 模块插件只提供 Composable 内容，不需要各自声明 Activity。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        UiSettings.attach(this)

        setContent {
            SasaBoxTheme(
                pureBlack = UiSettings.pureBlack,
                dynamicColor = UiSettings.dynamicColor,
                themeSource = UiSettings.themeSource,
                customAccent = UiSettings.customAccent,
                density = UiSettings.density,
            ) {
                SasaBoxApp()
            }
        }
    }
}