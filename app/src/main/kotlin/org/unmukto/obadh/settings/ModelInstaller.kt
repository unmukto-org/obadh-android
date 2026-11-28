package org.unmukto.obadh.settings

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

/**
 * The engine opens artifacts by filesystem path, and APK assets are not files,
 * so the bundled ObadhModels are copied into app storage once per app version.
 * Runs off the main thread; the keyboard degrades to deterministic-only until done.
 */
object ModelInstaller {
    private const val ASSET_ROOT = "ObadhModels"
    private val FILES = listOf(
        "autocorrect/bn.fst",
        "autocorrect/en_bn_loanwords.fst",
        "autosuggest/autosuggest-ngram-c64.bin",
        "emoji/emoji.bin",
        "emoji/emoji-bn.bin",
        "emoji/emoji-bn-search.bin",
    )

    /**
     * Copied when the APK carries them; the engine degrades without them. The
     * learned transliteration channel is optional so a build without the model
     * still types with the rule-based channels.
     */
    private val OPTIONAL_FILES = listOf(
        "autocorrect/translit.bin",
    )

    fun modelsDir(context: Context): File = File(context.applicationContext.filesDir, "models")

    /** How long the last copy took, or null if nothing needed copying. For the About/debug tooling. */
    @Volatile var lastInstallMillis: Long? = null
        private set

    @Synchronized
    fun ensureInstalled(context: Context): File {
        lastInstallMillis = null
        val app = context.applicationContext
        val dir = modelsDir(app)
        val stamp = File(dir, ".installed")
        val version = app.packageManager.getPackageInfo(app.packageName, 0).let {
            "${it.versionName}:${PackageInfoCompat.getLongVersionCode(it)}"
        }
        val complete = FILES.all { File(dir, it).exists() }
        if (complete && stamp.exists() && stamp.readText() == version) return dir

        val started = android.os.SystemClock.elapsedRealtime()
        fun install(rel: String) {
            val target = File(dir, rel)
            target.parentFile?.mkdirs()
            val tmp = File(target.path + ".tmp")
            app.assets.open("$ASSET_ROOT/$rel").use { input -> tmp.outputStream().use { input.copyTo(it) } }
            check(tmp.renameTo(target)) { "Could not install $rel" }
        }
        FILES.forEach(::install)
        var installed = FILES.size
        OPTIONAL_FILES.forEach { rel ->
            if (assetExists(app, rel)) { install(rel); installed++ }
            else File(dir, rel).delete()
        }
        stamp.writeText(version)
        lastInstallMillis = android.os.SystemClock.elapsedRealtime() - started
        android.util.Log.i("ObadhModels", "installed $installed artifacts in ${lastInstallMillis} ms")
        return dir
    }

    private fun assetExists(context: Context, rel: String): Boolean {
        val parent = rel.substringBeforeLast('/', "")
        val name = rel.substringAfterLast('/')
        val path = if (parent.isEmpty()) ASSET_ROOT else "$ASSET_ROOT/$parent"
        return context.assets.list(path)?.contains(name) == true
    }
}
