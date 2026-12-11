package com.example.dengbaoevidence

import android.app.Application
import com.example.dengbaoevidence.data.DataRepository
import com.example.dengbaoevidence.data.EvidenceDatabase
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class EvidenceApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
      // Recovery is limited to files created by interrupted project imports.
      runCatching { repository.cleanupOrphanedProjectImports(File(filesDir, "originals")) }
    }
  }

  val repository: DataRepository by lazy {
    DataRepository(EvidenceDatabase.getInstance(this))
  }
}

