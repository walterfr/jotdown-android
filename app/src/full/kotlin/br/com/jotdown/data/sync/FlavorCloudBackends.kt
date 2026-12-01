package br.com.jotdown.data.sync

import br.com.jotdown.data.sync.onedrive.OneDriveAuth
import br.com.jotdown.data.sync.onedrive.OneDriveBackend

/** Destinations that exist only in the full flavor. */
object FlavorCloudBackends {
    fun extra(): List<CloudBackend> =
        if (OneDriveAuth.isConfigured()) listOf(OneDriveBackend) else emptyList()
}
