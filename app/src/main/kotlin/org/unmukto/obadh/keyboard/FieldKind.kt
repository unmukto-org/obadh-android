package org.unmukto.obadh.keyboard

import android.text.InputType

/** The kind of field being typed into, from its input type. Decides which fields stay literal. */
enum class FieldKind(val forcesEnglish: Boolean = false) {
    TEXT,
    EMAIL(true),
    /**
     * Not forced into English. Android has no web search field type, so browsers mark their
     * address bar, which is also their search box, as a web address: Chrome does it on purpose,
     * to keep keyboards from autocorrecting addresses. A web address field follows the
     * keyboard's language, so Bangla searches work there and English types addresses.
     */
    URL,
    PASSWORD(true),
    NAME,
    NUMBER,
    PHONE;

    companion object {
        /** Typed as is: passwords, numbers and phones always; emails with smart fields on. */
        fun literal(inputType: Int, smartFields: Boolean): Boolean {
            val field = ofInputType(inputType)
            return field == PASSWORD || field == NUMBER || field == PHONE || (smartFields && field.forcesEnglish)
        }

        /** The engine may read the text before the cursor: Bangla, in a field that is not literal. */
        fun readsContext(language: String, inputType: Int, smartFields: Boolean) =
            language == "bn" && !literal(inputType, smartFields)

        /**
         * Typing teaches the personal store: a field the engine reads, outside incognito (which
         * covers fields that ask for no personalized learning) and with personalized suggestions on.
         */
        fun learns(language: String, inputType: Int, smartFields: Boolean, incognito: Boolean, personalized: Boolean) =
            readsContext(language, inputType, smartFields) && !incognito && personalized

        fun ofInputType(type: Int): FieldKind {
            val variation = type and InputType.TYPE_MASK_VARIATION
            return when (type and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER ->
                    if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) PASSWORD else NUMBER
                InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> PHONE
                InputType.TYPE_CLASS_TEXT -> when (variation) {
                    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                    InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> EMAIL
                    InputType.TYPE_TEXT_VARIATION_URI -> URL
                    InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
                    InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS -> NAME
                    InputType.TYPE_TEXT_VARIATION_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                    InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> PASSWORD
                    else -> TEXT
                }
                else -> TEXT
            }
        }
    }
}
