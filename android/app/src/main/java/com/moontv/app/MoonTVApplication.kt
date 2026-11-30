package com.moontv.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.moontv.app.core.AppContainer
import com.moontv.app.core.ImageHeaderInterceptor
import java.io.File
import okhttp3.OkHttpClient

/**
 * 全局容器：初始化 Rust Core（UniFFI 绑定）与图片加载器。
 *
 * 注意：`MoonTvClient` / `moonTvClient(...)` 由 uniffi-bindgen 生成，
 * 生成脚本见 tools/build-rust.sh。首次构建需先执行该脚本。
 */
class MoonTVApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        val dbPath = File(filesDir, "moontv.db").absolutePath
        val downloadDir = File(getExternalFilesDir(null) ?: filesDir, "downloads").absolutePath
        AppContainer.init(dbPath, downloadDir)
    }

    /**
     * 豆瓣图床必须带 Referer 才回图（不带 = 418，带外站 = 403）。
     * 原版是服务端代理抓图，原生端没有这一层，就用拦截器补齐请求头。
     */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor(ImageHeaderInterceptor())
                    .build()
            }
            .crossfade(180)
            .respectCacheHeaders(false)
            .build()
}
