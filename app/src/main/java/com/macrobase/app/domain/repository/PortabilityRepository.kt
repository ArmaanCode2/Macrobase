package com.macrobase.app.domain.repository

import com.macrobase.app.domain.model.BackupValidationResult
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.ImportResult
import com.macrobase.app.domain.model.MacroBaseBackupData
import java.io.InputStream
import java.io.OutputStream

/**
 * Repository interface governing offline data backup export, archive validation, and transactional restoration.
 */
interface PortabilityRepository {

    /**
     * Reads all user-owned data from Room and DataStore and constructs a portable Backup container.
     */
    suspend fun exportAllUserData(): MacroBaseBackupData

    /**
     * Writes the complete backup data as a ZIP archive with SHA-256 manifest to an OutputStream.
     */
    suspend fun writeBackupArchive(outputStream: OutputStream)

    /**
     * [writeBackupArchive], and how many stored diary, weight and water records it left out because
     * their day cannot be written as a date (audit of 13 Dec, BUG-007). A repository that leaves
     * nothing out keeps this default.
     */
    suspend fun writeBackupArchiveCountingLeftOut(outputStream: OutputStream): Int {
        writeBackupArchive(outputStream)
        return 0
    }

    /**
     * Inspects and validates a backup ZIP archive from an InputStream.
     */
    suspend fun validateBackupArchive(inputStream: InputStream): BackupValidationResult

    /**
     * Restores backup data transactionally into the local database and preferences.
     */
    suspend fun importUserData(backupData: MacroBaseBackupData, mode: ImportMode): ImportResult
}
