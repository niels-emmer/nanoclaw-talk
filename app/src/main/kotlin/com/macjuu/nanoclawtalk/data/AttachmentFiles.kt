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

    /** Where a fetched host attachment is cached; null for an unsafe (path-like) name. */
    fun cacheFile(
        seq: Long,
        name: String,
    ): File? = if (isValidName(name)) File(File(cacheDir, seq.toString()), name) else null

    companion object {
        /**
         * An attachment name from a host event is untrusted: accept only a plain basename (no
         * separators, not `.` / `..`, bounded length) so it can never escape the storage dirs.
         */
        fun isValidName(name: String): Boolean =
            name.isNotEmpty() &&
                name.length <= 120 &&
                name != "." &&
                name != ".." &&
                !name.contains('/') &&
                !name.contains('\\') &&
                File(name).name == name
    }
}
