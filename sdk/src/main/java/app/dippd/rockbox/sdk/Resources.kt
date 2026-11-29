package app.dippd.rockbox.sdk

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource

val LocalPluginResources: ProvidableCompositionLocal<Resources?> = staticCompositionLocalOf { null }

@Composable
fun pluginResources(): Resources = LocalPluginResources.current ?: LocalContext.current.resources

@Composable
fun pluginString(@StringRes id: Int, vararg args: Any): String {
    val res = pluginResources()
    return if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
}

@Composable
fun pluginVector(@DrawableRes id: Int): ImageVector {
    val res = pluginResources()
    return remember(res, id) { ImageVector.vectorResource(null, res, id) }
}

fun Resources.vector(@DrawableRes id: Int): ImageVector = ImageVector.vectorResource(null, this, id)
