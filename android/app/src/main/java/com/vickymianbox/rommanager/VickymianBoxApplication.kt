package com.vickymianbox.rommanager

import android.app.Application
import com.vickymianbox.rommanager.artwork.ArtworkRepository
import com.vickymianbox.rommanager.data.CatalogVaultReader
import com.vickymianbox.rommanager.data.SecurePrefsStore
import com.vickymianbox.rommanager.data.VaultKeyMaterial
import com.vickymianbox.rommanager.download.ArchiveAuthClient
import com.vickymianbox.rommanager.download.DownloadRepository
import com.vickymianbox.rommanager.update.UpdateRepository

class VickymianBoxApplication : Application() {
    lateinit var prefsStore: SecurePrefsStore
        private set
    lateinit var vaultReader: CatalogVaultReader
        private set
    lateinit var artworkRepository: ArtworkRepository
        private set
    lateinit var archiveAuthClient: ArchiveAuthClient
        private set
    lateinit var downloadRepository: DownloadRepository
        private set
    lateinit var updateRepository: UpdateRepository
        private set

    override fun onCreate() {
        super.onCreate()
        prefsStore = SecurePrefsStore(this)
        vaultReader = CatalogVaultReader(
            source = CatalogVaultReader.AssetVaultSource(this, "catalogs.vmb"),
            secret = VaultKeyMaterial.getVaultSecret()
        )
        artworkRepository = ArtworkRepository(this)
        archiveAuthClient = ArchiveAuthClient()
        downloadRepository = DownloadRepository(this, prefsStore, archiveAuthClient)
        updateRepository = UpdateRepository(this)
    }
}
