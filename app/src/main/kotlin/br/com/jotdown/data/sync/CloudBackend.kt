package br.com.jotdown.data.sync

import android.content.Context
import java.io.File

/**
 * A backup destination (Google Drive, WebDAV, OneDrive). Sign-in stays outside
 * this interface: each backend has its own settings screen.
 */
interface CloudBackend {
    /** Id estável: "gdrive", "webdav", "onedrive". Usado em preferências. */
    val id: String
    /** Nome exibido na interface. */
    val displayName: String
    /** Compilado neste flavor e configurado (ex.: client ID presente). */
    fun isAvailable(context: Context): Boolean
    /** Conta conectada ou credenciais preenchidas. */
    fun isConnected(context: Context): Boolean
    /** E-mail/usuário para exibir, ou null. */
    fun accountLabel(context: Context): String?
    /** Envia um zip já gerado pelo BackupUtil, substituindo o backup anterior. */
    suspend fun uploadBackup(context: Context, zip: File): Result<Unit>
    /** Baixa o backup mais recente para [dest]. Não restaura. */
    suspend fun downloadLatestBackup(context: Context, dest: File): Result<Unit>
}
