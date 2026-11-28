package com.ruiw.agent

import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** 判断 IP 是否为公网地址（拦截本机、内网、链路本地、CGNAT 等）。 */
fun isPublicAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress ||
        address.isLoopbackAddress ||
        address.isLinkLocalAddress ||
        address.isSiteLocalAddress ||
        address.isMulticastAddress
    ) return false

    val b = address.address
    if (b.size == 4) {
        val o0 = b[0].toInt() and 0xff
        val o1 = b[1].toInt() and 0xff
        if (o0 == 0) return false
        if (o0 == 100 && o1 in 64..127) return false      // CGNAT
        if (o0 == 198 && (o1 == 18 || o1 == 19)) return false
        if (o0 >= 240) return false
    } else if (b.size == 16) {
        val o0 = b[0].toInt() and 0xff
        if ((o0 and 0xfe) == 0xfc) return false           // fc00::/7
    }
    return true
}

/** DNS 解析后再次检查，防止域名被解析到内网地址。 */
private object PublicOnlyDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val all = Dns.SYSTEM.lookup(hostname)
        if (all.any { !isPublicAddress(it) }) {
            throw UnknownHostException("不允许访问内网或特殊 IP 地址")
        }
        return all
    }
}

object Http {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"

    private val base: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(Interceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", UA).build())
        })
        .build()

    /** DuckDuckGo 搜索用。 */
    val search: OkHttpClient = base

    /** 读取网页用：不跟随跳转，只允许公网地址。 */
    val web: OkHttpClient = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .dns(PublicOnlyDns)
        .build()

    /** DeepSeek API 用。 */
    val api: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
}
