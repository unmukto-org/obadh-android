package org.unmukto.obadh.engine

object EngineInfo {
    /** The C ABI this bridge is built for; [ObadhModel.open] refuses a library with another. */
    const val ABI_VERSION = 4

    fun version(): String = String(ObadhNative.engineVersion(), Charsets.UTF_8)
    fun abiVersion(): Int = ObadhNative.abiVersion()

    internal fun checkAbi() = check(ObadhNative.abiVersion() == ABI_VERSION) { "Bridge built against a different engine C ABI" }
}
