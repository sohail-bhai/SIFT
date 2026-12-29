package com.sohail.sift

import android.app.Application
import com.sohail.sift.data.analysis.MediaAnalysisCoordinator
import com.sohail.sift.data.local.DataStoreSettingsRepository
import com.sohail.sift.data.local.PendingTrashStore
import com.sohail.sift.data.local.PrivacyShieldStore
import com.sohail.sift.data.local.SettingsRepository
import com.sohail.sift.data.local.SiftDatabaseHelper
import com.sohail.sift.data.local.SqliteTriageStore
import com.sohail.sift.data.local.TriageStore
import com.sohail.sift.data.local.WidgetSync
import com.sohail.sift.data.media.GalleryDataSource
import com.sohail.sift.data.media.MediaAnalyzer
import com.sohail.sift.data.media.MediaStoreRepository
import com.sohail.sift.data.media.MediaTrashManager
import com.sohail.sift.data.media.PrivacyShareHelper
import com.sohail.sift.data.media.TrashCoordinator
import com.sohail.sift.widget.GlanceWidgetSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class AppContainer(application: Application) {
    private val dbHelper: SiftDatabaseHelper by lazy { SiftDatabaseHelper(application) }
    val triageStore: TriageStore by lazy { SqliteTriageStore(dbHelper) }
    val settingsRepository: SettingsRepository by lazy { DataStoreSettingsRepository(application) }
    val galleryDataSource: GalleryDataSource by lazy { MediaStoreRepository(application) }
    val trashCoordinator: TrashCoordinator by lazy { MediaTrashManager(application) }
    val mediaAnalyzer: MediaAnalyzer by lazy { MediaAnalysisCoordinator(application, triageStore, settingsRepository) }
    val widgetSync: WidgetSync by lazy { GlanceWidgetSync(application) }
    val pendingTrashStore: PendingTrashStore by lazy { PendingTrashStore(application) }
}

class SiftApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Keep a synchronous copy of the privacy-shield choice for the first frame in onCreate.
        val app = this
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            container.settingsRepository.settingsFlow.collect { settings ->
                PrivacyShieldStore.setSecureEnabled(app, settings.blockScreenshots || settings.appLockEnabled)
            }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            PrivacyShareHelper.clearShareCache(app)
        }
    }
}
