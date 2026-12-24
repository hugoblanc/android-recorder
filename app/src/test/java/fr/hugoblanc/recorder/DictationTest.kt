package fr.hugoblanc.recorder

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationTest {
    @Test
    fun `a dictation is separated from the word before it`() {
        assertEquals("Salut.", DictationService.spaced("", "Salut."))
        assertEquals("Salut.", DictationService.spaced("\n", "Salut."))
        assertEquals("salut", DictationService.spaced("(", "salut"))
        assertEquals(" Salut.", DictationService.spaced(".", "Salut."))
    }

    @Test
    fun `password fields are recognised`() {
        val text = InputType.TYPE_CLASS_TEXT
        assertTrue(DictationService.isPassword(text or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(DictationService.isPassword(text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertTrue(DictationService.isPassword(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(DictationService.isPassword(text or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertFalse(DictationService.isPassword(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
    }
}
