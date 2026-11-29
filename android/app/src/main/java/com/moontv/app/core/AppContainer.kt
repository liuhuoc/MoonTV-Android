package com.moontv.app.core

import com.moontv.core.MoonTvClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 依赖容器 —— 把 Rust Core 的实例集中在这里，避免到处传。
 *
 * 由 uniffi-bindgen 生成的 Kotlin 绑定提供 MoonTvClient 类型。
 */
object AppContainer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var client: MoonTvClient
        private set

    val appScope: CoroutineScope get() = scope

    fun init(dbPath: String, downloadDir: String) {
        if (::client.isInitialized) return
        client = MoonTvClient(dbPath, downloadDir)
    }
}
