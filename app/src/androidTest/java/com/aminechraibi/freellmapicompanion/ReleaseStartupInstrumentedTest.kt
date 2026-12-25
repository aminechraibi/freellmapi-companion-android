package com.aminechraibi.freellmapicompanion

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.aminechraibi.freellmapicompanion.widget.WidgetCommandQueue
import com.aminechraibi.freellmapicompanion.widget.WidgetCommandWorker
import com.aminechraibi.freellmapicompanion.widget.EnqueueOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Cold-start instrumentation tests verifying WorkManager, Room's WorkDatabase_Impl,
 * Application container startup, and MainActivity launch.
 *
 * Designed to catch R8 stripping regressions (such as missing RoomDatabase no-arg constructors)
 * when run on a real device or Android emulator.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseStartupInstrumentedTest {

    @Test
    fun workDatabaseImplNoArgConstructorIsPreservedAndInstantiable() {
        val implClass = Class.forName("androidx.work.impl.WorkDatabase_Impl")
        val ctor = implClass.getDeclaredConstructor()
        ctor.isAccessible = true
        val instance = ctor.newInstance()
        assertNotNull(instance)
    }

    @Test
    fun workManagerInitializerNoArgConstructorIsPreserved() {
        val initClass = Class.forName("androidx.work.WorkManagerInitializer")
        val ctor = initClass.getDeclaredConstructor()
        assertNotNull(ctor)
    }

    @Test
    fun workManagerDatabaseInitializesAndPersistsWorkSafely() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val wm = WorkManager.getInstance(appContext)
        val uniqueName = "release_startup_smoke_check"

        val request = OneTimeWorkRequestBuilder<WidgetCommandWorker>()
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()

        wm.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.REPLACE, request).result.get(10, TimeUnit.SECONDS)
        val infos = wm.getWorkInfosForUniqueWork(uniqueName).get(10, TimeUnit.SECONDS)
        assertTrue("Expected enqueued work info to be persisted in WorkDatabase", infos.isNotEmpty())

        wm.cancelUniqueWork(uniqueName).result.get(10, TimeUnit.SECONDS)
    }

    @Test
    fun mainActivityColdStartsWithoutCrashing() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(BuildConfig.APPLICATION_ID, appContext.packageName)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull(activity)
                assertFalse(activity.isFinishing)
                val app = activity.application as FreeLLMApplication
                assertNotNull(app.container.serverRepository)
                assertNotNull(app.container.widgetCommandQueue)
            }
        }
    }

    @Test
    fun widgetCommandQueueSerializesStopDuringStartOnDevice() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = appContext.getSharedPreferences("instrumented_queue_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val queue = WidgetCommandQueue(prefs)
        assertTrue(queue.enqueue(WidgetCommandWorker.CMD_START) is EnqueueOutcome.Enqueued)
        assertEquals(WidgetCommandWorker.CMD_START, queue.pollNext()?.command)

        val stopOutcome = queue.enqueue(WidgetCommandWorker.CMD_STOP)
        assertTrue(stopOutcome is EnqueueOutcome.Enqueued)
        assertTrue((stopOutcome as EnqueueOutcome.Enqueued).interruptActiveStart)
        prefs.edit().clear().commit()
    }
}
