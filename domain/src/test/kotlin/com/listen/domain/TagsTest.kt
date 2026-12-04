package com.listen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TagsTest {
    @Test
    fun `year accepts 1 to 9999 only`() {
        assertNull(TextField.Year.validate("1999"))
        assertNull(TextField.Year.validate(" 2024 "))
        assertEquals(TextField.Year, TextField.Year.validate("0")?.field)
        assertEquals(TextField.Year, TextField.Year.validate("10000")?.field)
        assertEquals(TextField.Year, TextField.Year.validate("199x")?.field)
    }

    @Test
    fun `track and disc numbers accept n or n over total`() {
        for (field in listOf(TextField.TrackNumber, TextField.DiscNumber)) {
            assertNull(field.validate("3"))
            assertNull(field.validate("3/12"))
            assertNull(field.validate("12 / 12"))
            assertEquals(field, field.validate("0")?.field)
            assertEquals(field, field.validate("13/12")?.field)
            assertEquals(field, field.validate("3/")?.field)
            assertEquals(field, field.validate("1/2/3")?.field)
            assertEquals(field, field.validate("three")?.field)
        }
    }

    @Test
    fun `free text fields accept anything, including the raw album tag`() {
        assertNull(TextField.Album.validate("Anything / at all"))
        assertNull(TextField.Lyrics.validate("line one\nline two"))
        assertTrue(TextField.Lyrics.multiline)
        assertFalse(TextField.Title.multiline)
    }

    @Test
    fun `patch normalizes intent per field`() {
        val patch = TagPatch(
            text = mapOf(
                TextField.Title to Edit.Set("  New Title "),
                TextField.Artist to Edit.Set("   "),
                TextField.Genre to Edit.Clear,
                TextField.Year to Edit.Keep,
            ),
        )
        assertEquals(Edit.Set("New Title"), patch.edit(TextField.Title))
        assertEquals(Edit.Clear, patch.edit(TextField.Artist))
        assertEquals(Edit.Clear, patch.edit(TextField.Genre))
        assertEquals(Edit.Keep, patch.edit(TextField.Year))
        assertEquals(Edit.Keep, patch.edit(TextField.Lyrics))
    }

    @Test
    fun `a patch of only keeps is empty`() {
        assertTrue(TagPatch().isEmpty)
        assertTrue(TagPatch(text = mapOf(TextField.Title to Edit.Keep)).isEmpty)
        assertFalse(TagPatch(text = mapOf(TextField.Title to Edit.Clear)).isEmpty)
        assertFalse(TagPatch(artwork = Edit.Clear).isEmpty)
    }

    @Test
    fun `problems lists only invalid set values`() {
        val patch = TagPatch(
            text = mapOf(
                TextField.Year to Edit.Set("abc"),
                TextField.TrackNumber to Edit.Set("4/2"),
                TextField.DiscNumber to Edit.Set(" "),
                TextField.Title to Edit.Set("fine"),
            ),
        )
        assertEquals(setOf(TextField.Year, TextField.TrackNumber), patch.problems().map { it.field }.toSet())
    }

    @Test
    fun `field values merge across a selection`() {
        assertEquals(FieldValue.Empty, FieldValue.merge(emptyList()))
        assertEquals(FieldValue.Empty, FieldValue.merge(listOf(null, " ")))
        assertEquals(FieldValue.Same("Rock"), FieldValue.merge(listOf("Rock", "Rock ")))
        assertEquals(FieldValue.Mixed, FieldValue.merge(listOf("Rock", null)))
        assertEquals(FieldValue.Mixed, FieldValue.merge(listOf("Rock", "Pop")))
    }

    @Test
    fun `artwork accepts only jpeg and png`() {
        Artwork(byteArrayOf(1), "image/png")
        assertThrows(IllegalArgumentException::class.java) { Artwork(byteArrayOf(1), "image/gif") }
    }
}
