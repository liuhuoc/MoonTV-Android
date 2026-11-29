package com.moontv.app

import android.app.Application
import com.moontv.app.core.AppContainer
import java.io.File

/**
 * 全局容器：初始化 Rust Core（UniFFI 绑定）。
 *
 * 注意：`MoonTvClient` / `moonTvClient(...)` 由 uniffi-bindgen 生成，
 * 生成脚本见 tools/build-rust.sh。首次构建需先执行该脚本。
 */
class MoonTVApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val dbPath = File(filesDir, "moontv.db").absolutePath
        val downloadDir = File(getExternalFilesDir(null) ?: filesDir, "downloads").absolutePath
        AppContainer.init(dbPath, downloadDir)
    }
}
