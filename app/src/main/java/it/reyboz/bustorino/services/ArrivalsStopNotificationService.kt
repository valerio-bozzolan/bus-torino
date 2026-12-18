/*
	BusTO  - Service components
    Copyright (C) 2026 Fabio Mazza

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package it.reyboz.bustorino.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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
import it.reyboz.bustorino.backend.Palina
import it.reyboz.bustorino.backend.Passaggio
import kotlinx.coroutines.isActive

class ArrivalsStopNotificationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var stopId: String? = null
    private var sources: Array<String> = emptyArray()
    private lateinit var arrivalsRepo : ArrivalsRepository
    private var lastPalina : Palina? = null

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

        startForeground(NOTIF_ID, buildNotification("Arrivals"))
        ArrivalsStopServiceState.setRunning(true)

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
        ArrivalsStopServiceState.setStop(stopRun)
        //if (job?.isActive != true) {
        if(job?.isActive == true) job?.cancel()
        job = scope.launch {
                while (isActive) {
                    var messageText = ""
                    try {
                        val palinaRes = arrivalsRepo.fetchArrivals(stopRun, fetchers, object : ArrivalsRepository.Listener {

                        })
                        if(palinaRes.fetcherResult == Fetcher.Result.OK){
                            val palina = palinaRes.data!!
                            palina.sortRoutes()
                            palina.sortAllPassaggi()
                            lastPalina  = palina
                            //if(isActive) updateNotification(palina)
                            messageText = buildMessage(palina)

                        } else{
                            messageText += "Error: ${palinaRes.fetcherResult.name}"
                        }
                    } catch (e: Exception) {
                        messageText += "Errore: ${e.message}"
                    }
                    if(!isActive) break
                    updateNotification(messageText)
                    delay(15.seconds)
                }
            }
        //}
        return START_REDELIVER_INTENT
    }

    private fun buildNotification(text: String): Notification {
        val launchIntent = Intent(this, ActivityPrincipal::class.java)
        //use this to trigger ActivityPrincipal
        launchIntent.data = "http://www.gtt.to.it/cms/percorari/arrivi?palina=${stopId}".toUri()

        val notification=  NotificationCompat.Builder(this, Notifications.ARRIVAL_TIMES_CHANNELS_ID)
            .setSmallIcon(R.drawable.ic_baseline_departure_board_24)
            //.setContentTitle("Stato")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true) // evita suoni/vibrazioni ad ogni update
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 15151521, launchIntent,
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
        ArrivalsStopServiceState.setRunning(false)
        stopSelf()
    }

    private fun buildMessage(palina: Palina): String{
        val sb = StringBuilder()
        val routes = palina.queryAllRoutes().filter { r-> r.numPassaggi()>0 }.sortedBy { r -> r.passaggi.first() }
        val context = applicationContext
        sb.append("${palina.ID} - ${palina.stopDisplayName}: ")
        for (i in routes.indices){
            val r = routes.get(i)
            if(r.numPassaggi()==0) continue

            val pass = r.passaggi.first()
            sb.append("${r.displayCode} @ ${pass.getGTTString()}")
            if( i<routes.size-1)
                sb.append(", ")
        }
        return sb.toString()
    }
    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification(text)) // stesso ID = aggiorna
    }

    override fun onDestroy() {
        scope.cancel()
        ArrivalsStopServiceState.setRunning(false)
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

        @JvmStatic
        fun startService(context: Context, stopID: String, sources: Array<Passaggio.Source>){
            val intent = Intent(context, ArrivalsStopNotificationService::class.java).apply {
                putExtra(EXTRA_STOP_ID, stopID)
                putExtra(EXTRA_FETCHER_SOURCES, sources.map{it.name}.toTypedArray())
            }
            ContextCompat.startForegroundService(context, intent)
        }

    }
}