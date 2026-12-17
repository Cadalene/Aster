package com.example.dengbaoevidence.ui.main

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.dengbaoevidence.data.DataRepository
import com.example.dengbaoevidence.data.EvidenceDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class OperationSafetyTest {
  @Test fun exportGrantsOnlySingleFileReadAccess() {
    val folder = Uri.parse("content://test/tree/documents")
    val file = Uri.parse("content://test/tree/documents/document/result.zip")
    val export = VerifiedExport(file, folder, "result.zip", 100, "application/zip", "已校验")
    val send = export.fileIntent(true)
    assertEquals(Intent.ACTION_SEND, send.action)
    assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
    assertEquals(1, send.clipData!!.itemCount)
    assertEquals(file, send.clipData!!.getItemAt(0).uri)
    assertEquals(file, IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
    assertNull(send.data)
    assertEquals(file, export.fileIntent(false).data)
  }

  @Test fun galleryTaskBlocksSnapshotsAndDeletesUntilFinished() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = Room.inMemoryDatabaseBuilder(context, EvidenceDatabase::class.java).build()
    val repo = DataRepository(db)
    val project = repo.createProject("测试")
    val item = db.evidenceDao().getDevices(project).single().items.single().item
    val vm = EvidenceViewModel(repo)
    try {
      withContext(Dispatchers.Main) {
        // The failed read resumes on Main only after all the synchronous guards below.
        vm.importPhotos(item.id, context, listOf(Uri.parse("content://invalid.aster/no-image")))
        assertEquals(item.id, vm.gallerySave.value?.itemId)
        vm.exportProjectPackage(project, context, Uri.EMPTY)
        assertNull(vm.exportProgress.value)
        vm.prepareBackup(context, Uri.EMPTY)
        assertNull(vm.backupPreflight.value)
        var deleted: Boolean? = null
        vm.deleteProject(project) { deleted = it }
        assertEquals(false, deleted)
      }
      withTimeout(5000) { vm.gallerySave.first { it == null } }
      assertNotNull(db.evidenceDao().getProject(project))
      assertEquals(SaveStatus.FAILED, vm.saveStatuses.value[item.id]?.photo)
      assertEquals(SaveStatus.IDLE, vm.saveStatuses.value[item.id]?.note)
    } finally {
      vm.viewModelScope.cancel()
      db.close()
    }
  }
}
