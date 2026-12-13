package com.saini.rainroute

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Posts NEA's forecast for the day every morning around 7:00 AM. */
class DailyForecastWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result = try {
        val t = NeaApi.today()
        val outlook = runCatching { NeaApi.outlook().lines().take(2).joinToString("\n") }.getOrDefault("")
        val body = t.full + if (outlook.isNotEmpty()) "\n\nComing up:\n$outlook" else ""
        Notifier.daily(applicationContext, "Today: ${t.short}", body)
        Result.success()
    } catch (e: Exception) {
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }

    companion object {
        private const val NAME = "daily_forecast"

        fun schedule(ctx: Context, hour: Int = 7) {
            val sgt = TimeZone.getTimeZone("Asia/Singapore")
            val now = Calendar.getInstance(sgt)
            val next = Calendar.getInstance(sgt).apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
            }
            val delay = next.timeInMillis - now.timeInMillis
            val req = PeriodicWorkRequestBuilder<DailyForecastWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(NAME)
        }
    }
}
