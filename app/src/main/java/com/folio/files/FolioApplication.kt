package com.folio.files

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.folio.files.data.FileTagsStore
import com.folio.files.data.FileTransferManager
import com.folio.files.data.FolioPreferences
import com.folio.files.data.StorageRepository
import java.io.File
import com.folio.files.engine.PosixLocalEngine
import com.folio.files.engine.SafDocumentEngine
import com.folio.files.engine.ShizukuController
import com.folio.files.engine.ShizukuEngine
import com.folio.files.engine.StorageAnalyzer
import com.folio.files.engine.UnifiedFileEngine
import com.folio.files.lan.LanTransferController
import com.folio.files.vault.VaultManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi

class FolioApplication : Application(), ImageLoaderFactory {

    lateinit var preferences: FolioPreferences
        private set

    lateinit var storageRepository: StorageRepository
        private set

    lateinit var shizukuController: ShizukuController
        private set

    lateinit var safEngine: SafDocumentEngine
        private set

    lateinit var fileEngine: UnifiedFileEngine
        private set

    val storageAnalyzer: StorageAnalyzer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        StorageAnalyzer(fileEngine)
    }

    val transferManager: FileTransferManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FileTransferManager(this, fileEngine)
    }

    val lanTransferController: LanTransferController by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LanTransferController(this, shizukuController) { storageRepository.getAllowedRootPaths() }
    }

    val tagsStore: FileTagsStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FileTagsStore(File(filesDir, "folio_tags.json"))
    }

    val vaultManager: VaultManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        VaultManager(
            vaultDir = File(filesDir, "vault"),
            ephemeralDir = File(cacheDir, "vault_ephemeral")
        )
    }

    override fun onCreate() {
        super.onCreate()
        preferences = FolioPreferences(this)
        storageRepository = StorageRepository(this)
        shizukuController = ShizukuController(this)
        shizukuController.register()

        val posixEngine = PosixLocalEngine()
        safEngine = SafDocumentEngine(
            context = this,
            primaryRoot = storageRepository.getPrimaryRootPath()
        )
        val shizukuEngine = ShizukuEngine(shizukuController)

        fileEngine = UnifiedFileEngine(
            context = this,
            posixEngine = posixEngine,
            safEngine = safEngine,
            shizukuEngine = shizukuEngine,
            allowedRootsProvider = { storageRepository.getAllowedRootPaths() },
            appLabelLookup = { pkg -> storageRepository.lookupAppLabel(pkg) }
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.22)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_thumbs"))
                    .maxSizeBytes(96L * 1024L * 1024L)
                    .build()
            }
            .fetcherDispatcher(Dispatchers.IO.limitedParallelism(4))
            .decoderDispatcher(Dispatchers.IO.limitedParallelism(3))
            .allowRgb565(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }
}
