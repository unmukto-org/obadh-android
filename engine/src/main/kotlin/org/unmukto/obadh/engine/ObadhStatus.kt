package org.unmukto.obadh.engine

/** The C ABI's one status enum (`obadh.h`). */
object ObadhStatus {
    const val OK = 0
    const val NULL_HANDLE = 1
    const val INVALID_ARGUMENT = 2
    const val INVALID_UTF8 = 3
    const val MALFORMED_INPUT = 4
    const val INPUT_TOO_LONG = 5
    const val UNSUPPORTED_MODE = 6
    const val NO_MODEL = 7
    const val UNREADABLE_FILE = 8
    const val INVALID_ARTIFACT = 9
    const val BOUND_TO_OTHER_FILES = 10
    const val PERSONAL_STORE_NEWER = 11
    const val PERSONAL_STORE_CORRUPT = 12
    const val PERSONAL_STORE_BEFORE_CLEAR = 13
    const val PERSONAL_STORE_TOO_LARGE = 14
    const val UNKNOWN_EVENT = 15
    const val UNKNOWN_RECEIPT = 16
    const val NOT_SUPPLIED = 17
}
