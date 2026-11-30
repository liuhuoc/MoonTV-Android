package com.moontv.app.core

import okhttp3.Interceptor
import okhttp3.Response

/**
 * 图片请求的请求头修正。
 *
 * 豆瓣图床有防盗链：不带 Referer 返回 418，带别的站点 Referer 返回 403，
 * 只有 Referer 是豆瓣自己才给图。原版是走服务端代理抓图，原生端没有代理这一层，
 * 所以直接在 OkHttp 拦截器里补 Referer —— 效果等价，还省一次中转。
 *
 * 其它源的海报大多也校验 Referer，统一补成图片自己的站点根路径即可通过。
 */
class ImageHeaderInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host.lowercase()
        val isDouban = host.endsWith("doubanio.com") || host.endsWith("douban.com")

        val builder = request.newBuilder()
        if (isDouban) {
            builder.header("Referer", "https://m.douban.com/")
            builder.header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36",
            )
        } else if (request.header("Referer") == null) {
            builder.header("Referer", "${request.url.scheme}://${request.url.host}/")
        }

        return chain.proceed(builder.build())
    }
}
