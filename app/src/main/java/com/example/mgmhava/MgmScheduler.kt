package com.example.mgmhava

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

object MgmScheduler {
    fun scheduleNextRefresh(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val minutes = MgmStorage.getRefreshMinutes(context)
        val pi = PendingIntent.getBroadcast(
            context, 9001, Intent(context, MgmAlarmReceiver::class.java).apply { action = "ACTION_MGM_PERIODIC_TICK" },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + minutes * 60 * 1000L
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) } catch (_: Exception) { am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
    }

    fun scheduleMorningSummary(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context, 9002, Intent(context, MgmMorningReceiver::class.java).apply { action = "ACTION_MGM_MORNING_SUMMARY" },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (!MgmStorage.isMorningSummaryEnabled(context)) { am.cancel(pi); return }
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 30); set(Calendar.SECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi) } catch (_: Exception) { am.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi) }
    }

    fun ensureFallbackWork(context: Context) {
        val minutes = maxOf(15, MgmStorage.getRefreshMinutes(context)).toLong()
        val req = PeriodicWorkRequestBuilder<MgmUpdateWorker>(minutes, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("MgmHavaPeriodicFallback", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun triggerImmediateUpdate(context: Context, sendMorningNotif: Boolean = false) {
        scheduleNextRefresh(context); scheduleMorningSummary(context); ensureFallbackWork(context)
        val data = Data.Builder().putBoolean("morning_summary", sendMorningNotif).build()
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<MgmUpdateWorker>().setInputData(data).build())
    }
}

class MgmAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MgmScheduler.scheduleNextRefresh(context)
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<MgmUpdateWorker>().build())
    }
}
class MgmMorningReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = MgmScheduler.triggerImmediateUpdate(context, sendMorningNotif = true)
}
class MgmBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) MgmScheduler.triggerImmediateUpdate(context)
    }
}
