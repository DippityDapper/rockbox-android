package app.dippd.music.plugins

import android.content.Context
import dalvik.system.PathClassLoader
import java.util.concurrent.ConcurrentHashMap

class PluginClassLoader(
    dexPath: String,
    librarySearchPath: String?,
    private val host: ClassLoader,
) : PathClassLoader(dexPath, librarySearchPath, Context::class.java.classLoader) {
    private val defined = ConcurrentHashMap.newKeySet<String>()

    fun defines(className: String): Boolean = className in defined

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        findLoadedClass(name)?.let { return it }
        if (isHostInternal(name)) throw ClassNotFoundException("$name is internal to Rockbox")
        if (isShared(name)) {
            try {
                return host.loadClass(name)
            } catch (_: ClassNotFoundException) {
            }
        }
        return super.loadClass(name, resolve)
    }

    override fun findClass(name: String): Class<*> {
        val found = super.findClass(name)
        defined += name
        return found
    }

    companion object {
        val SHARED_PREFIXES = listOf(
            "app.dippd.rockbox.sdk.",
            "kotlin.",
            "kotlinx.",
            "androidx.",
            "coil3.",
            "okhttp3.",
            "okio.",
            "org.jetbrains.annotations.",
            "org.intellij.lang.annotations.",
        )
        private const val HOST_PREFIX = "app.dippd.music."

        fun isShared(name: String): Boolean = SHARED_PREFIXES.any { name.startsWith(it) }

        fun isHostInternal(name: String): Boolean = name.startsWith(HOST_PREFIX)
    }
}
