package org.unmukto.obadh.settings

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import org.unmukto.obadh.engine.ObadhModel
import java.io.File

/**
 * The engine maps its files by path, and APK assets are not files, so the bundled models are
 * copied into app storage once per installed APK: into a directory named for the install,
 * staged and renamed so a half-copied set is never opened. Older sets are deleted afterwards.
 * Every model file, obadh-lm included, ships in the APK (scripts/fetch-models.py); this is
 * the one place that decides where the keyboard reads them from.
 *
 * Layout: `models/<install>/` holds the engine's files under their fixed names
 * ([ObadhModel.FILES], what `obadh_model_open` reads) and `emoji/` the emoji panel's catalogs.
 */
object ModelInstaller {
    private const val ASSET_ROOT = "ObadhModels"
    private val PANEL_FILES = listOf("emoji/emoji.bin", "emoji/emoji-bn-search.bin")

    fun modelsRoot(context: Context): File = File(context.applicationContext.filesDir, "models")

    /** How long the last copy took, or null if nothing needed copying. For the debug tooling. */
    @Volatile var lastInstallMillis: Long? = null
        private set

    /** The directory of the installed set, copying it first when this APK's set is not there. */
    @Synchronized
    fun ensureInstalled(context: Context): File {
        lastInstallMillis = null
        val app = context.applicationContext
        val root = modelsRoot(app)
        val name = app.packageManager.getPackageInfo(app.packageName, 0).let {
            "${PackageInfoCompat.getLongVersionCode(it)}-${it.lastUpdateTime}"
        }
        val dir = File(root, name)
        if (!dir.isDirectory) {
            val started = android.os.SystemClock.elapsedRealtime()
            val staging = File(root, ".$name.staging")
            staging.deleteRecursively()
            val engine = app.assets.list("$ASSET_ROOT/engine").orEmpty().filter { it in ObadhModel.FILES }
            check(ObadhModel.BN_FST in engine) { "The APK carries no ${ObadhModel.BN_FST}" }
            engine.forEach { copy(app, "engine/$it", File(staging, it)) }
            PANEL_FILES.forEach { copy(app, it, File(staging, it)) }
            check(staging.renameTo(dir)) { "Could not install the models" }
            lastInstallMillis = android.os.SystemClock.elapsedRealtime() - started
            android.util.Log.i("ObadhModels", "installed ${engine.size} model files in $lastInstallMillis ms")
        }
        root.listFiles()?.filter { it.name != name }?.forEach { it.deleteRecursively() }
        return dir
    }

    private fun copy(context: Context, asset: String, target: File) {
        target.parentFile?.mkdirs()
        context.assets.open("$ASSET_ROOT/$asset").use { input -> target.outputStream().use { input.copyTo(it, 1 shl 16) } }
    }
}
