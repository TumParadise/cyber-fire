package com.cyberfile.app.domain.model

/** Broad kind of a file, decided by its extension only (no content sniffing). */
enum class FileCategory { IMAGES, VIDEOS, AUDIO, DOCUMENTS, APK, ARCHIVES, OTHER }

private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "raw", "dng", "tif", "tiff")
private val videoExt = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "m4v", "ts", "mpg", "mpeg")
private val audioExt = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus", "amr", "wma", "mid", "midi")
private val documentExt = setOf(
    "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp",
    "csv", "md", "epub", "html", "htm", "xml", "json"
)
private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz")
private val apkExt = setOf("apk", "apks", "xapk", "apkm")

/** Lower-case extension without the dot, or "" when the name has none (or only a leading dot). */
fun extensionOf(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase()
}

/** A regular file the app can extract itself (ZIP only for now). */
fun FileItem.isZip(): Boolean = !isDirectory && extensionOf(name) == "zip"

fun categoryOf(name: String): FileCategory {
    val ext = extensionOf(name)
    return when {
        ext in imageExt -> FileCategory.IMAGES
        ext in videoExt -> FileCategory.VIDEOS
        ext in audioExt -> FileCategory.AUDIO
        ext in apkExt -> FileCategory.APK
        ext in archiveExt -> FileCategory.ARCHIVES
        ext in documentExt -> FileCategory.DOCUMENTS
        else -> FileCategory.OTHER
    }
}
