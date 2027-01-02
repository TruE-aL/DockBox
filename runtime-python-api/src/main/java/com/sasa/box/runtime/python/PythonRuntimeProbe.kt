package com.sasa.box.runtime.python

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * 主 App 侧对「独立 Python 运行时 APK」的识别与健康检查。
 *
 * 检查顺序：包是否安装 → 版本是否满足 → 服务组件是否存在 → 签名是否与主程序一致。
 * 全部通过才视为可用；UI 与 RemotePythonRuntime 都用它给出明确错误提示。
 */
object PythonRuntimeProbe {

    const val PACKAGE = "com.sasa.box.runtime.python"
    const val SERVICE_CLASS = "com.sasa.box.runtime.python.PythonRuntimeHostService"
    /**
     * 与主 App 的单调 versionCode 策略同步：
     * 当前热修复基线 v0.2.1 → versionCode 20100（> v0.2.0 的旧值 1）。
     */
    const val MIN_VERSION_CODE = 20100L

    data class Status(
        val installed: Boolean,
        val compatible: Boolean,
        val versionName: String? = null,
        val versionCode: Long = 0L,
        val signatureMatches: Boolean = false,
        val servicePresent: Boolean = false,
        val message: String,
    )

    @Suppress("DEPRECATION")
    fun inspect(context: Context): Status {
        val pm = context.packageManager
        val packageInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                pm.getPackageInfo(PACKAGE, 0)
            }
        }.getOrNull()

        if (packageInfo == null) {
            return Status(
                installed = false,
                compatible = false,
                message = "未安装 Python 运行时 APK（$PACKAGE）",
            )
        }

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            packageInfo.versionCode.toLong()
        }
        val versionName = packageInfo.versionName

        val signatureMatches = runCatching {
            pm.checkSignatures(PACKAGE, context.packageName) == PackageManager.SIGNATURE_MATCH
        }.getOrDefault(false)

        val component = ComponentName(PACKAGE, SERVICE_CLASS)
        val servicePresent = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getServiceInfo(component, PackageManager.ComponentInfoFlags.of(0))
            } else {
                pm.getServiceInfo(component, 0)
            }
            true
        }.getOrDefault(false)

        val message = when {
            !servicePresent -> "运行时 APK 缺少服务组件，请安装最新运行时"
            !signatureMatches -> "运行时签名与主程序不一致，请安装同一次构建的运行时 APK"
            versionCode < MIN_VERSION_CODE -> "运行时版本过旧（需要 versionCode >= $MIN_VERSION_CODE）"
            else -> "已安装且可用"
        }
        val compatible = servicePresent && signatureMatches && versionCode >= MIN_VERSION_CODE

        return Status(
            installed = true,
            compatible = compatible,
            versionName = versionName,
            versionCode = versionCode,
            signatureMatches = signatureMatches,
            servicePresent = servicePresent,
            message = message,
        )
    }
}
