package com.example.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Silent JobScheduler worker keeping Kaiba Cell signaling & incoming call listeners warm
 * in the background without displaying an ongoing foreground-service notification.
 */
class BackgroundKeepAliveJobService : JobService() {

  private val jobScope = CoroutineScope(
    SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> }
  )
  private var activeJob: Job? = null

  override fun onStartJob(params: JobParameters?): Boolean {
    activeJob?.cancel()
    activeJob = jobScope.launch {
      try {
        runCatching {
          val engine = KaibaCellEngine.getInstance(applicationContext)
          engine.ensureStartedInBackground()
          val state = engine.uiState.value
          if (state.isUnlocked) {
            NativeBackgroundBridge.markServiceRunning(true)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
              CommunicationKeepAliveService.start(applicationContext, state.displayName)
            }
          }
        }
      } finally {
        runCatching { jobFinished(params, false) }
      }
    }
    return true
  }

  override fun onStopJob(params: JobParameters?): Boolean {
    activeJob?.cancel()
    activeJob = null
    return true
  }

  override fun onDestroy() {
    activeJob?.cancel()
    activeJob = null
    jobScope.cancel()
    super.onDestroy()
  }

  companion object {
    private const val JOB_ID_PERIODIC = 4101
    private const val JOB_ID_IMMEDIATE = 4102

    fun schedule(context: Context): Boolean {
      val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        ?: return false
      val component = ComponentName(context, BackgroundKeepAliveJobService::class.java)
      val builder = JobInfo.Builder(JOB_ID_PERIODIC, component)
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPersisted(true)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        builder.setPeriodic(15L * 60L * 1000L, 5L * 60L * 1000L)
      } else {
        builder.setPeriodic(15L * 60L * 1000L)
      }
      return runCatching {
        scheduler.schedule(builder.build()) == JobScheduler.RESULT_SUCCESS
      }.getOrDefault(false)
    }

    fun scheduleImmediateWake(context: Context): Boolean {
      val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        ?: return false
      val component = ComponentName(context, BackgroundKeepAliveJobService::class.java)
      val job = JobInfo.Builder(JOB_ID_IMMEDIATE, component)
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setMinimumLatency(1200L)
        .setOverrideDeadline(5000L)
        .build()
      return runCatching {
        scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
      }.getOrDefault(false)
    }

    fun cancel(context: Context) {
      val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        ?: return
      runCatching {
        scheduler.cancel(JOB_ID_PERIODIC)
        scheduler.cancel(JOB_ID_IMMEDIATE)
      }
    }
  }
}
