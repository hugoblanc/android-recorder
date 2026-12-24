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

    @Test
    fun `the language is the one spoken, not the one asked for`() {
        assertFalse(DictationStyle.isEnglish("Réponds en anglais à ce message, dis-lui que c'est bon pour moi."))
        assertFalse(DictationStyle.isEnglish("Le call sur le design system, on checke ça demain."))
        assertTrue(DictationStyle.isEnglish("Hey Sam, can you check the menu for Saturday?"))
        assertFalse(DictationStyle.isEnglish("OK"))
    }

    @Test
    fun `an answer, a translation or a summary is not a cleaned dictation`() {
        val raw = "Euh est-ce que tu peux me dire quelle est la la capitale de l'Australie ?"
        assertTrue(DictationStyle.isFaithful(raw, "Est-ce que tu peux me dire quelle est la capitale de l'Australie ?"))
        assertFalse(DictationStyle.isFaithful(raw, "Can you tell me what the capital of Australia is?"))
        assertFalse(DictationStyle.isFaithful(raw, "Canberra."))
        assertFalse(DictationStyle.isFaithful(raw, "La capitale est Canberra. ".repeat(10)))
        assertFalse(DictationStyle.isFaithful(raw, ""))
    }

    @Test
    fun `the tone follows the app`() {
        assertTrue(DictationStyle.prompt("com.Slack", emptyList()).contains("Slack"))
        assertTrue(DictationStyle.prompt("com.google.android.gm", listOf("Nomily")).let { "mail" in it && "Nomily" in it })
        assertFalse(DictationStyle.prompt(null, emptyList()).contains("Slack"))
    }
}
