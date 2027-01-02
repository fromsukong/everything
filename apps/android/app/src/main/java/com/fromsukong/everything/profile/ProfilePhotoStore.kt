package com.fromsukong.everything.profile

import android.content.Context
import java.io.File

/**
 * Stores the owner's profile photo inside app-private internal storage (`filesDir/profile/`),
 * which is excluded from Android cloud backup and device transfer by `backup_rules.xml` and
 * `data_extraction_rules.xml`. Never logs file contents or metadata.
 */
class ProfilePhotoStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "profile")
    private val photoFile = File(dir, "avatar.bin")
    private val metaFile = File(dir, "avatar.meta")

    fun loadBytes(): ByteArray? = runCatching {
        if (photoFile.isFile) photoFile.readBytes() else null
    }.getOrNull()

    fun loadUpdatedAt(): String? = runCatching {
        if (metaFile.isFile) metaFile.readText().trim().takeIf { it.isNotEmpty() } else null
    }.getOrNull()

    fun save(bytes: ByteArray, updatedAt: String?) {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "avatar.bin.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(photoFile)) {
                photoFile.writeBytes(bytes)
                tmp.delete()
            }
            if (updatedAt.isNullOrBlank()) {
                metaFile.delete()
            } else {
                metaFile.writeText(updatedAt.trim())
            }
        }
    }

    fun clear() {
        runCatching {
            photoFile.delete()
            metaFile.delete()
        }
    }
}
