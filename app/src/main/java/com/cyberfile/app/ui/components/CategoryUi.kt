package com.cyberfile.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.ui.graphics.vector.ImageVector
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.FileCategory

fun FileCategory.icon(): ImageVector = when (this) {
    FileCategory.IMAGES -> Icons.Default.Image
    FileCategory.VIDEOS -> Icons.Default.Movie
    FileCategory.AUDIO -> Icons.Default.MusicNote
    FileCategory.DOCUMENTS -> Icons.Default.Description
    FileCategory.APK -> Icons.Default.Android
    FileCategory.ARCHIVES -> Icons.Default.FolderZip
    FileCategory.OTHER -> Icons.Default.AttachFile
}

@StringRes
fun FileCategory.labelRes(): Int = when (this) {
    FileCategory.IMAGES -> R.string.category_images
    FileCategory.VIDEOS -> R.string.category_videos
    FileCategory.AUDIO -> R.string.category_audio
    FileCategory.DOCUMENTS -> R.string.category_documents
    FileCategory.APK -> R.string.category_apk
    FileCategory.ARCHIVES -> R.string.category_archives
    FileCategory.OTHER -> R.string.category_other
}
