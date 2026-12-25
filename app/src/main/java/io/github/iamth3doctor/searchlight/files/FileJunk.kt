package io.github.iamth3doctor.searchlight.files

/**
 * What file search leaves out: system, cache and thumbnail junk, never your own files (hidden
 * ones included). Pure Kotlin, JVM-tested; Settings lists these rules with their counts.
 */
object FileJunk {

    enum class Rule {
        /** .thumbnails, .Thumbs: pictures of pictures the gallery made. */
        THUMBNAILS,
        /** cache, .cache, caches folders. */
        CACHE,
        /** .Trash folders, .trashed-… and .pending-… files (deleted or half-written). */
        TRASH,
        /** Android/data and Android/obb: private to each app; Android blocks them anyway. */
        APP_PRIVATE,
        /** .nomedia, Thumbs.db, .DS_Store, desktop.ini: markers and OS metadata, not documents. */
        MARKERS,
    }

    /** The rule that excludes the folder [relativeDir] ("Download/x", no leading slash), or null. */
    fun ofDir(relativeDir: String): Rule? {
        val d = relativeDir.trim('/').lowercase()
        if (d == "android/data" || d.startsWith("android/data/") || d == "android/obb" || d.startsWith("android/obb/")) return Rule.APP_PRIVATE
        for (seg in d.split('/')) {
            when {
                seg == ".thumbnails" || seg == ".thumbs" -> return Rule.THUMBNAILS
                seg == "cache" || seg == ".cache" || seg == "caches" -> return Rule.CACHE
                seg == ".trash" || seg.startsWith(".trash-") || seg == ".trashes" -> return Rule.TRASH
            }
        }
        return null
    }

    /** The rule that excludes a file called [name], or null. */
    fun ofName(name: String): Rule? {
        val n = name.lowercase()
        return when {
            n == ".nomedia" || n == "thumbs.db" || n == ".ds_store" || n == "desktop.ini" -> Rule.MARKERS
            n.startsWith(".trashed-") || n.startsWith(".pending-") -> Rule.TRASH
            else -> null
        }
    }

    /** A dotfile, or anything inside a dot folder: listed, but marked hidden. */
    fun isHidden(relativeDir: String, name: String): Boolean =
        name.startsWith('.') || relativeDir.startsWith('.') || relativeDir.contains("/.")
}
