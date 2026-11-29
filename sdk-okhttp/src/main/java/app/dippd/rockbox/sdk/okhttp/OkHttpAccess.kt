package app.dippd.rockbox.sdk.okhttp

import app.dippd.rockbox.sdk.PluginContext
import okhttp3.OkHttpClient

interface OkHttpAccess {
    val okHttpClient: OkHttpClient
}

val PluginContext.okHttp: OkHttpClient
    get() = (this as? OkHttpAccess)?.okHttpClient ?: error("This Rockbox doesn't share an HTTP client")
