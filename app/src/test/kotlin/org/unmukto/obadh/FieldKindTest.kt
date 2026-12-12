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

    @Test fun banglaTextIsReadAndOtherLanguagesAreNot() {
        val message = text or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        assertTrue(FieldKind.readsContext("bn", message, true))
        assertFalse(FieldKind.readsContext("en", message, true))
        val email = text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        assertFalse(FieldKind.readsContext("bn", email, true))
        assertTrue(FieldKind.readsContext("bn", email, false))
    }
}
