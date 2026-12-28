package com.macjuu.nanoclawtalk.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AttachmentFilesTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `only plain alphanumeric basenames are accepted`() {
        assertTrue(AttachmentFiles.isValidName("photo-1.jpg"))
        assertTrue(AttachmentFiles.isValidName("photo-3f2a-4b1c.jpg"))
        assertTrue(AttachmentFiles.isValidName("a"))

        assertFalse(AttachmentFiles.isValidName(""))
        assertFalse(AttachmentFiles.isValidName("."))
        assertFalse(AttachmentFiles.isValidName(".."))
        assertFalse(AttachmentFiles.isValidName(".hidden.jpg"))
        assertFalse(AttachmentFiles.isValidName("../secret.jpg"))
        assertFalse(AttachmentFiles.isValidName("a/b.jpg"))
        assertFalse(AttachmentFiles.isValidName("a\\b.jpg"))
        assertFalse(AttachmentFiles.isValidName("photo\u0000.jpg"))
        assertFalse(AttachmentFiles.isValidName("photo\n.jpg"))
        assertFalse(AttachmentFiles.isValidName("x".repeat(121) + ".jpg"))
    }

    @Test
    fun `cacheFile requires a positive seq and a valid name`() {
        val files = AttachmentFiles(File(tempFolder.root, "sent"), File(tempFolder.root, "cache"))
        assertNotNull(files.cacheFile(4, "photo-1.jpg"))
        assertNull(files.cacheFile(0, "photo-1.jpg"))
        assertNull(files.cacheFile(-1, "photo-1.jpg"))
        assertNull(files.cacheFile(4, "../photo-1.jpg"))
        assertNull(files.findSent("../photo-1.jpg"))
    }
}
