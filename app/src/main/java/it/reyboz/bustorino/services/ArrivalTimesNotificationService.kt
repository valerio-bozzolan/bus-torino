package it.reyboz.bustorino.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import it.reyboz.bustorino.ActivityPrincipal
import it.reyboz.bustorino.R
import it.reyboz.bustorino.backend.Notifications
import it.reyboz.bustorino.viewmodels.ArrivalsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import androidx.core.net.toUri
import it.reyboz.bustorino.backend.Fetcher
import kotlinx.coroutines.isActive

class ArrivalTimesNotificationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var stopId: String? = null
    private var sources: Array<String> = emptyArray()
    private lateinit var arrivalsRepo : ArrivalsRepository

    override fun onCreate() {
        super.onCreate()
        Notifications.createArrivalsNotificationsChannel(applicationContext)
        arrivalsRepo = ArrivalsRepository(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, buildNotification("Caricamento..."))

        if(intent!=null) {
            stopId = intent.getStringExtra(EXTRA_STOP_ID)
            sources = intent.getStringArrayExtra(EXTRA_FETCHER_SOURCES) ?: emptyArray()
        }
        val fetchers = ArrivalsRepository.constructFetchersFromStrList(sources)
        if (stopId.isNullOrBlank() || sources.isEmpty()) {
            Log.w(DEBUG_TAG, "Missing extras, stopping service")
            stopEverything()
            return START_NOT_STICKY
        }
        val stopRun = stopId+""
        if (job?.isActive != true) {
            job = scope.launch {
                while (isActive) {
                    var text = ""
                    try {
                        val palinaRes = arrivalsRepo.fetchArrivals(stopRun, fetchers, object : ArrivalsRepository.Listener {

                        })
                        if(palinaRes.fetcherResult == Fetcher.Result.OK){
                            text += "OK"
                        } else{
                            text += "Error: ${palinaRes.fetcherResult.name}"
                        }
                    } catch (e: Exception) {
                        text += "Errore: ${e.message}"
                    }
                    if(!isActive) break
                    updateNotification(text)
                    delay(30.seconds)
                }
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun buildNotification(text: String): Notification {
        val launchIntent = Intent(this, ActivityPrincipal::class.java)
        //use this to trigger ActivityPrincipal
        launchIntent.data = "http://www.gtt.to.it/cms/percorari/arrivi?palina=${stopId}".toUri()

        val notification=  NotificationCompat.Builder(this, Notifications.ARRIVAL_TIMES_CHANNELS_ID)
            .setSmallIcon(R.drawable.ic_baseline_departure_board_24)
            .setContentTitle("Stato")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true) // evita suoni/vibrazioni ad ogni update
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, launchIntent,
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(
                R.drawable.baseline_close_16, applicationContext.getString(R.string.stop_service_notification),
                PendingIntent.getService(
                    this, 1,
                    Intent(this, this::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
        //add for android 14
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notification.deleteIntent = PendingIntent.getService(
                this, 2,
                Intent(this, this::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE
            )
        }
        return notification
    }

    private fun stopEverything() {
        job?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)         // toglie la notifica
        stopSelf()
    }


    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification(text)) // stesso ID = aggiorna
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? = null

    companion object {
        const val NOTIF_ID = 1
        const val EXTRA_STOP_ID = "stopId"
        const val EXTRA_FETCHER_SOURCES = "fetcherSources"
        const val EXTRA_LINE = "lineToUse"

        const val DEBUG_TAG = "BusTO-ArrivalsStopService"
        const val ACTION_STOP = "it.reyboz.bustorino.action.STOP_ARRIVALS_UPDATES"

    }
}