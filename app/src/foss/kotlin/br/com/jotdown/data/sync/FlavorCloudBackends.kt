package br.com.jotdown.data.sync

/** FOSS builds ship no extra backends (OneDrive is full-only). */
object FlavorCloudBackends {
    fun extra(): List<CloudBackend> = emptyList()
}
