package org.unmukto.obadh

import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.unmukto.obadh.engine.EngineInfo
import org.unmukto.obadh.engine.ObadhModel
import java.io.File

/**
 * The host build of the bridge (`cargo build --release` in rust/obadh-jni) and the fetched
 * models (scripts/fetch-models.py). Tests that need them are skipped without them, or fail when
 * OBADH_REQUIRE_ENGINE=1 (CI).
 */
object RealEngine {
    val modelDir = File("src/main/assets/ObadhModels/engine")

    private val loaded: Boolean by lazy { runCatching { EngineInfo.abiVersion() == EngineInfo.ABI_VERSION }.getOrDefault(false) }

    val model: ObadhModel? by lazy {
        if (!loaded || !File(modelDir, ObadhModel.BN_FST).exists()) null
        else (ObadhModel.open(modelDir) as? ObadhModel.Opened.Ready)?.model
    }

    private fun need(what: String, present: Boolean) {
        if (present) return
        if (System.getenv("OBADH_REQUIRE_ENGINE") == "1") fail("$what is required (OBADH_REQUIRE_ENGINE=1)")
        assumeTrue("$what absent", false)
    }

    fun requireLibrary() = need("The host bridge library", loaded)

    fun requireModel(): ObadhModel {
        requireLibrary()
        need("The model files", model != null)
        return model!!
    }
}
