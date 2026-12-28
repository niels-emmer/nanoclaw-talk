package com.macjuu.nanoclawtalk.data

import java.io.File

/**
 * App-private storage for photos: [sentDir] keeps the compressed JPEG of every photo this
 * device sent (so the bubble and its echo render without a download), and [cacheDir] holds
 * images fetched back from the host (history replay / reinstall). The host is the source of
 * truth; both directories are disposable and excluded from backup with the rest of app data.
 */
class AttachmentFiles(
    val sentDir: File,
    val cacheDir: File,
) {
    fun sentFile(name: String): File = File(sentDir, name)

    /** The own sent copy of an upload, if the name is a plain basename and the file exists. */
    fun findSent(name: String): File? =
        if (isValidName(name)) sentFile(name).takeIf { it.isFile && it.length() > 0 } else null

    /** Where a fetched host attachment is cached; null for an unsafe name or a bad seq. */
    fun cacheFile(
        seq: Long,
        name: String,
    ): File? = if (seq > 0 && isValidName(name)) File(File(cacheDir, seq.toString()), name) else null

    companion object {
        /** Plain basename: starts alphanumeric, then letters, digits, `.`, `_` or `-`. */
        private val NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,119}$")

        /**
         * An attachment name from a host event is untrusted: accept only a plain basename
         * (no separators, control characters, or leading dot, bounded length) so it can never
         * escape the storage dirs or create hidden/colliding files.
         */
        fun isValidName(name: String): Boolean = NAME.matches(name)
    }
}
