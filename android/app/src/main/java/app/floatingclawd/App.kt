package app.floatingclawd

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.glance.appwidget.updateAll
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class App : Application() {
    /** Outlives any screen, so closing the app or the pop-up never cuts a save or a sync short. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    open val repo by lazy { Repo(SupabaseApi(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY), PhoneDisk(this)) }

    override fun onCreate() {
        super.onCreate()
        Reminder.createChannel(this)
        scope.launch { Alarms.schedule(this@App) }
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "every-15-minutes", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).build(),
        )
    }

    /** Shows an edit everywhere, then sends it as soon as there is a connection. */
    suspend fun afterEdit() {
        if (!online()) repo.setOffline(true)
        showEverywhere()
        WorkManager.getInstance(this).enqueueUniqueWork(
            "send-edits", ExistingWorkPolicy.REPLACE, // safe to cut short: what wasn't confirmed is sent again
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build(),
        )
    }

    suspend fun sync(): SyncResult {
        val before = repo.state.value
        val result = repo.sync()
        val after = repo.state.value
        if (before.session?.userId != after.session?.userId || before.saved.copy(syncedAt = null) != after.saved.copy(syncedAt = null)) showEverywhere()
        return result
    }

    /** The one place that redraws the widget and the reminder. An instant-update push can call this later. */
    suspend fun showEverywhere() {
        ClawdWidget().updateAll(this)
        Reminder.refresh(this)
    }

    fun online() = getSystemService(ConnectivityManager::class.java).activeNetwork != null
}

val Context.app get() = applicationContext as App

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        val result = app.sync()
        ClawdWidget().updateAll(app) // also moves Clawd's mood along with the time of day
        return if (result == SyncResult.OFFLINE && app.repo.state.value.waiting > 0) Result.retry() else Result.success()
    }
}
