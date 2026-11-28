package com.cyberfile.app.domain.model

/**
 * ตำแหน่งไฟล์ที่ไม่บังคับให้ Domain layer ขึ้นกับ java.io.File
 *
 * DirectPath รองรับระบบเดิม
 * DocumentUri เตรียมไว้สำหรับ Storage Access Framework
 * MediaUri เตรียมไว้สำหรับ MediaStore
 */
sealed interface FileLocation {
    val value: String

    data class DirectPath(
        override val value: String
    ) : FileLocation

    data class DocumentUri(
        override val value: String
    ) : FileLocation

    /** Read through Shizuku, for folders that normal file access cannot open. */
    data class ShizukuPath(
        override val value: String
    ) : FileLocation

    data class MediaUri(
        override val value: String
    ) : FileLocation
}
