package com.eventflow.couple

import android.app.Application
import com.eventflow.couple.data.ApiClient
import com.eventflow.couple.data.AppRepository
import com.eventflow.couple.data.AuthApi
import com.eventflow.couple.data.AuthManager
import com.eventflow.couple.data.SecureSessionStore
import com.eventflow.couple.data.db.AppDatabase
import com.eventflow.couple.sync.ExportManager
import com.eventflow.couple.sync.SyncManager

class EventFlowApp : Application() {
    lateinit var repository: AppRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.build(this)
        val store = SecureSessionStore(this)
        val authApi = AuthApi { store.deviceId() }
        val authManager = AuthManager(authApi, store, db.dao())
        val apiClient = ApiClient(authManager)
        val syncManager = SyncManager(apiClient, db, authManager)
        val exportManager = ExportManager(this, syncManager)
        repository = AppRepository(db, authManager, syncManager, exportManager)
    }
}
