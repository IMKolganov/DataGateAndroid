package com.imkolganov.datagate.logger

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class CrashUploadWorkSchedulerTest {

    private lateinit var context: Context
    private lateinit var workManager: WorkManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val config = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .setTaskExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
    }

    private fun infos(): List<WorkInfo> =
        workManager.getWorkInfosForUniqueWork(WORK_NAME).get()

    @Test
    fun enqueue_createsSingleWorkRequest() {
        CrashUploadWorkScheduler.enqueue(context)

        assertEquals(1, infos().size)
    }

    @Test
    fun enqueue_whileWorkPending_keepsRetryRequestInsteadOfDroppingIt() {
        // Worker schedules the 429 retry while its own work is still unfinished (network
        // constraint unmet in the test harness => first request stays ENQUEUED).
        CrashUploadWorkScheduler.enqueue(context)
        CrashUploadWorkScheduler.enqueue(context, initialDelaySeconds = 60L)

        val states = infos().map { it.state }
        assertEquals("retry request must not be ignored", 2, states.size)
        assertTrue(states.contains(WorkInfo.State.BLOCKED))
    }

    @Test
    fun enqueue_negativeDelay_isTreatedAsZero() {
        CrashUploadWorkScheduler.enqueue(context, initialDelaySeconds = -5L)

        assertEquals(1, infos().size)
    }

    private companion object {
        const val WORK_NAME = "crash_upload_batch"
    }
}
