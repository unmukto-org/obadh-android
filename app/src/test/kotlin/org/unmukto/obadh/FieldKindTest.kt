package org.unmukto.obadh

import android.text.InputType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.unmukto.obadh.keyboard.FieldKind

/** Which fields the engine may read: never a password, whatever the settings. */
class FieldKindTest {
    private val text = InputType.TYPE_CLASS_TEXT
    private val passwords = listOf(
        text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
    )

    @Test fun passwordsAreNeverRead() {
        for (type in passwords) for (smart in listOf(true, false)) {
            assertTrue(FieldKind.literal(type, smart))
            assertFalse(FieldKind.readsContext("bn", type, smart))
        }
    }

    @Test fun numbersAndPhonesAreNeverRead() {
        for (type in listOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME))
            assertFalse(FieldKind.readsContext("bn", type, false))
    }

    @Test fun everyOtherBanglaFieldIsReadAsBefore() {
        val variations = listOf(InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_PERSON_NAME,
            InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
            InputType.TYPE_TEXT_VARIATION_FILTER, InputType.TYPE_TEXT_VARIATION_PHONETIC, InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT)
        for (variation in variations) for (flags in listOf(0, InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS))
            assertTrue(variation.toString(), FieldKind.readsContext("bn", text or variation or flags, true))
    }

    @Test fun aNoLearningFieldIsReadButNeverLearns() {
        val message = text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
        assertTrue(FieldKind.learns("bn", message, true, incognito = false, personalized = true))
        // Incognito (or a field asking for no personalized learning) and personalization off:
        // the field is still read and ranked, and teaches nothing.
        for ((incognito, personalized) in listOf(true to true, false to false, true to false)) {
            assertTrue(FieldKind.readsContext("bn", message, true))
            assertFalse(FieldKind.learns("bn", message, true, incognito, personalized))
        }
        for (type in passwords) assertFalse(FieldKind.learns("bn", type, false, incognito = false, personalized = true))
        assertFalse(FieldKind.learns("en", message, true, incognito = false, personalized = true))
    }

    @Test fun aBrowserAddressBarTypesTheKeyboardsLanguage() {
        // Chrome's address bar, which is also its search box (UrlBar.onCreateInputConnection).
        val addressBar = text or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        for (smart in listOf(true, false)) {
            assertFalse(FieldKind.literal(addressBar, smart))
            assertTrue(FieldKind.readsContext("bn", addressBar, smart))
            assertFalse(FieldKind.readsContext("en", addressBar, smart))
        }
    }

    @Test fun banglaTextIsReadAndOtherLanguagesAreNot() {
        val message = text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertTrue(FieldKind.readsContext("bn", message, true))
        assertFalse(FieldKind.readsContext("en", message, true))
        val email = text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        assertFalse(FieldKind.readsContext("bn", email, true))
        assertTrue(FieldKind.readsContext("bn", email, false))
    }
}
