// Copyright (c) 2026 IQ Online Studio. MIT.
package com.iqonli.ezcd.widget

import android.app.job.*
import android.content.*
import android.os.*
import com.iqonli.ezcd.countdown.*
import com.iqonli.ezcd.data.CountdownIo

/** Independent persisted fallback: an OEM-delayed alarm must not be our only trigger. */
class WidgetRefreshJob : JobService() {
    @Volatile private var current: JobParameters? = null
    private val handler=Handler(Looper.getMainLooper())
    override fun onStartJob(params: JobParameters): Boolean {
        current=params;running=true
        CountdownIo.execute {
            if(current!==params) return@execute
            val result=runCatching { WidgetMidnightRefresh.refreshIfStale(applicationContext,"job") }
            handler.post {
                if(current!==params) return@post
                current=null;running=false
                jobFinished(params,result.isFailure)
                // A failed job keeps its OS backoff. A successful one plans the next local midnight.
                if(result.isSuccess) WidgetUpdateScheduler.ensureScheduled(applicationContext)
            }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { current=null;running=false;return true }
    override fun onDestroy() { current=null;running=false;handler.removeCallbacksAndMessages(null);super.onDestroy() }
    companion object {
        internal const val JOB_ID=18001
        @Volatile private var running=false
        internal fun schedule(context: Context,snapshot: CountdownTimeSnapshot) {
            if(running) return
            val stale=WidgetMidnightRefresh.stale(context,snapshot)
            val target=if(stale) snapshot.now.toInstant().toEpochMilli()+60_000 else WidgetMidnightRefresh.nextMillis(snapshot)
            val scheduler=context.getSystemService(JobScheduler::class.java)
            val old=scheduler.getPendingJob(JOB_ID)
            if(old?.extras?.getLong("target")==target) return
            // Do not keep postponing a catch-up job when several updates arrive in the same minute.
            if(stale && old!=null && old.extras.getLong("target")<=target) return
            val delay=(target-snapshot.now.toInstant().toEpochMilli()).coerceAtLeast(0)
            val job=JobInfo.Builder(JOB_ID,ComponentName(context,WidgetRefreshJob::class.java))
                .setMinimumLatency(delay).setOverrideDeadline(delay+60_000).setPersisted(true)
                .setBackoffCriteria(30_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setExtras(PersistableBundle().apply { putLong("target",target) }).build()
            check(scheduler.schedule(job)==JobScheduler.RESULT_SUCCESS) { "Widget fallback job rejected" }
        }
        internal fun cancel(context: Context) { context.getSystemService(JobScheduler::class.java).cancel(JOB_ID) }
    }
}

/** Only one wall-clock boundary callback exists while the process lives; no service is kept alive. */
internal object WidgetBoundaryClock {
    private val handler=Handler(Looper.getMainLooper())
    private var target=0L
    private var tick: Runnable?=null
    fun arm(context: Context,at: Long) { handler.post {
        if(target==at && tick!=null) return@post
        tick?.let(handler::removeCallbacks);target=at
        val app=context.applicationContext
        tick=Runnable {
            tick=null;target=0
            CountdownIo.execute {
                runCatching { WidgetMidnightRefresh.refreshIfStale(app,"boundary") }
                WidgetUpdateScheduler.ensureScheduled(app)
            }
        }.also { handler.postDelayed(it,(at-System.currentTimeMillis()).coerceAtLeast(1)) }
    } }
    fun cancel() { handler.post { tick?.let(handler::removeCallbacks);tick=null;target=0 } }
}
