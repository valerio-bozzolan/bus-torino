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
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import it.reyboz.bustorino.ActivityPrincipal
import it.reyboz.bustorino.R
import it.reyboz.bustorino.backend.*
import it.reyboz.bustorino.data.OldDataRepository
import it.reyboz.bustorino.util.PassaggiSorter
import it.reyboz.bustorino.viewmodels.ArrivalsRepository
import kotlinx.coroutines.*
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

class ArrivalsStopNotificationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    //ARGUMENTS
    private var stopId: String? = null
    private var sources: Array<String> = emptyArray()
    private var lineDisplayCode: String? = null
    private var minutesAlert: Int = -4
    private var lastMinutesAlert: Long = -100
    private var lineGtfsId: String? = null
    private var executor : ExecutorService? = null //val executor = Executors.newFixedThreadPool(2)
    private lateinit var oldRepo : OldDataRepository//(executor, application)
    private lateinit var arrivalsRepo : ArrivalsRepository
    private var lastPalina : Palina? = null
    private var stopFromDB = AtomicReference<Stop>()

    data class Upcoming(val route: Route, val passaggio: Passaggio, val minutes: Long)


    override fun onCreate() {
        super.onCreate()
        Notifications.createArrivalsWatchingChannel(applicationContext)
        Notifications.createArrivalsChannel(applicationContext)
        arrivalsRepo = ArrivalsRepository(applicationContext)
        val exe = Executors.newFixedThreadPool(2)
        oldRepo = OldDataRepository(exe, applicationContext)
        executor = exe
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this, WATCH_NOTIF_ID,
                buildNotification("Arrivals"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(WATCH_NOTIF_ID, buildNotification("Arrivals"))
        }
        ArrivalsStopServiceState.setRunning(true)

        if(intent!=null) {
            stopId = intent.getStringExtra(EXTRA_STOP_ID)
            sources = intent.getStringArrayExtra(EXTRA_FETCHER_SOURCES) ?: emptyArray()
            lineDisplayCode = intent.getStringExtra(EXTRA_LINE)
            lineGtfsId = intent.getStringExtra(EXTRA_LINE_GTFSID)
            minutesAlert = intent.getIntExtra(EXTRA_MINUTES_ALERT, -9)
        }
        val fetchers = ArrivalsRepository.constructFetchersFromStrList(sources)
        if (stopId.isNullOrBlank() || sources.isEmpty() || lineDisplayCode.isNullOrBlank()) {
            Log.w(DEBUG_TAG, "Missing extras, stopping service")
            stopEverything()
            return START_NOT_STICKY
        }
        val stopRun = stopId+""
        ArrivalsStopServiceState.setStop(stopRun)
        //run stop request from DB - this does not account when db changes
        oldRepo.requestStopsWithGtfsIDs(listOf("gtt:$stopId")){
            if(it.isSuccess) {
                val stopF = it.result!!.filter { s -> s.ID == stopId }
                if (stopF.isEmpty()) {
                } else{
                    stopFromDB.set(stopF[0])
                }
            }
        }

        if(job?.isActive == true) {
            job?.cancel()
            getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIF_ID)
        }
        lastMinutesAlert= -100 // reset
        job = scope.launch {
                while (isActive) {
                    var messageText = ""
                    try {
                        val palinaRes = arrivalsRepo.fetchArrivals(stopRun, fetchers, object : ArrivalsRepository.Listener {

                        })
                        //parse response
                        if(palinaRes.fetcherResult == Fetcher.Result.OK){
                            var palina = palinaRes.data!!
                            palina.sortRoutes()
                            palina.sortAllPassaggi()
                            stopFromDB.get()?.let{
                                palina = Palina.mergePaline(palina, Palina(it))!!
                            }
                            lastPalina = palina
                            //if(isActive) updateNotification(palina)
                            messageText = buildMessage(palina)
                            checkArrivalAlert(palina)
                        } else{
                            messageText += "Error: ${palinaRes.fetcherResult.name}"
                        }

                    } catch (e: Exception) {
                        messageText += "Errore: ${e.message}"
                    }
                    if(!isActive) break
                    updateWatchNotification(messageText)
                    delay(15.seconds)
                }
            }
        //}
        return START_REDELIVER_INTENT
    }

    private fun isRouteMatching(r: Route): Boolean{
        if(lineGtfsId!=null && r.gtfsId!=null)
            return lineGtfsId == r.gtfsId
        else
            return r.displayCode == lineDisplayCode
    }

    private fun openStopPendingIntent(): PendingIntent{
        val launchIntent = Intent(this, ActivityPrincipal::class.java)
        //use this to trigger ActivityPrincipal
        launchIntent.data = "http://www.gtt.to.it/cms/percorari/arrivi?palina=${stopId}".toUri()
        return PendingIntent.getActivity(
            this, 15151521, launchIntent,
            PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(text: String): Notification {
        val notification=  NotificationCompat.Builder(this, WATCH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle(getString(R.string.watch_stop_service_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true) // evita suoni/vibrazioni ad ogni update
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openStopPendingIntent()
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
        Log.d(DEBUG_TAG, "Stopping everything")
        job?.cancel()
        //cancel notification
        getSystemService(NotificationManager::class.java).cancel(ALERT_NOTIF_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)         // toglie la notifica
        ArrivalsStopServiceState.setRunning(false)
        stopSelf()
    }

    private fun buildMessage(palina: Palina): String{
        val sb = StringBuilder()
        val routes = palina.queryAllRoutes().filter { r-> r.numPassaggi()>0 }.sortedBy { r -> r.passaggi.first() }
        val context = applicationContext
        sb.append("${palina.ID} - ${palina.stopDisplayName}: $lineDisplayCode")
        for (i in routes.indices){
            val r = routes.get(i)
            if(r.numPassaggi()==0 || !isRouteMatching(r)) continue
            sb.append(" @ ")
            val passes = r.passaggi
            for (k in passes.indices){
                val p = passes.get(k)
                sb.append(p.getGTTString())
                if(k < passes.size-1)
                    sb.append(", ")
            }
            //val pass = r.passaggi.first()
            //sb.append("${r.displayCode} @ ${pass.getGTTString()}")
            //if( i<routes.size-1)
            //    sb.append(", ")

           //sb.append(r.passaggi.first().getGTTString())
        }
        sb.append("\n")

        sb.append(getString(R.string.from_lower_simple))
        sb.append(" ")
        sb.append(ArrivalsRepository.getDisplayArrivalsSource(palina.passaggiSourceIfAny, this))

        return sb.toString()
    }
    private fun updateWatchNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(WATCH_NOTIF_ID, buildNotification(text)) // stesso ID = aggiorna
    }


    /**
     * Build notification when the bus is near
     */
    private fun checkArrivalAlert(palina: Palina) {
        if (minutesAlert <= 0 || palina.totalNumberOfPassages == 0) return

        // dimentica i passaggi ormai passati
        //val now = ZonedDateTime.now()
        //alerted.removeAll { it.isBefore(now.minusMinutes(2)) }
        val routes = palina.routesWithPassages()
        var route: Route? = null
        for (r in routes){
            if (isRouteMatching(r)){
                route = r
                break
            }
        }
        if (route == null) {
            Log.e(DEBUG_TAG, "Route ${lineDisplayCode} with gtfsID ${lineGtfsId} not found in result palina, no check possible")
            return
        }
        if(route.passaggi.isEmpty()){
            Log.e(DEBUG_TAG, "Route ${lineDisplayCode} with gtfsID ${lineGtfsId} has no passaggi, no check possible")
            return
        }
        val passaggi = route.passaggi
        // We have to solve the same old sorting problem of GTTJSONFetcher
        // that Passaggi sometimes are paired between Realtime and non-RT and sometimes are not
        // For the time being, we just sort by plain arrival time, meaning that it might be that some passaggi are first
        // Better safe than sorry for missing a bus
        passaggi.sortBy { p -> p.arrivalTime }
        val now = Instant.now()
        val passaggio = passaggi.first()
        /*val upcomings = passaggi.map {
            p-> Upcoming(route,p,
            //fix "excluding" end, since the arrival times are always in minutes

            )
        }

         */
        val delta = Duration.between(now, passaggio.arrivalTime.toInstant())
        var deltaMins =delta.toMinutes()
        if(delta.toSecondsPart()>30) //round the minutes
            deltaMins+=1
        if (deltaMins > minutesAlert){
            //no notification to put, quit
            return
        }
        if(deltaMins == lastMinutesAlert){
            //do not update notification again
            return
        }
        Log.d(DEBUG_TAG, "Difference is ${delta.toMinutes()} mins + ${delta.toSecondsPart()} secs = $deltaMins mins to show")

        val strMinutes = if(deltaMins>1) getString(R.string.minutes_single) else getString(R.string.minute_single)
        val msgArriving = (if (deltaMins <= 0) getString(R.string.line_arriving_now)
        else getString(R.string.line_arriving_future_fill, deltaMins, strMinutes))+ if (
            passaggio.isInRealTime) " "+getString(R.string.real_time_arrival_lower) else ""

        val notif = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_baseline_departure_board_24)
            .setContentTitle(getString(R.string.bus_arrival_notification_title_fill, lineDisplayCode, msgArriving))
            .setContentText(getString(R.string.line_arriving_stop_fill, palina.makeTitle()))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(5 * 60_000)
            .setContentIntent(openStopPendingIntent())
            .build()

        getSystemService(NotificationManager::class.java).notify(ALERT_NOTIF_ID, notif)

        lastMinutesAlert = deltaMins
    }

    override fun onDestroy() {
        scope.cancel()
        ArrivalsStopServiceState.setRunning(false)
        super.onDestroy()
    }

    private fun Palina.routesWithPassages()= queryAllRoutes().filter { r-> r.numPassaggi()>0 }.sortedBy { r -> r.passaggi.first() }

    private fun Palina.makeTitle() = if(stopDisplayName!=null) "$ID - $stopDisplayName" else ID


    override fun onBind(intent: Intent): IBinder? = null

    companion object {
        const val WATCH_NOTIF_ID = 123456
        const val ALERT_NOTIF_ID = 18

        const val EXTRA_STOP_ID = "stopId"
        const val EXTRA_FETCHER_SOURCES = "fetcherSources"
        const val EXTRA_LINE = "lineToUse"
        const val EXTRA_MINUTES_ALERT = "minutesAlert"
        const val EXTRA_LINE_GTFSID = "gtfsIdToUse"

        const val DEBUG_TAG = "BusTO-ArrivalsStopService"
        const val ACTION_STOP = "it.reyboz.bustorino.action.STOP_ARRIVALS_UPDATES"

        const val ALERT_CHANNEL_ID = Notifications.ARRIVAL_TIMES_CHANNELS_ID
        const val WATCH_CHANNEL_ID = Notifications.ARRIVAL_TIMES_WATCH_ID

        @JvmStatic
        fun startService(context: Context, stopID: String, lineDisplayCode:String, lineGtfsId:String?, minutesAlert:Int, sources: Array<Passaggio.Source>){
            val intent = Intent(context, ArrivalsStopNotificationService::class.java).apply {
                putExtra(EXTRA_STOP_ID, stopID)
                putExtra(EXTRA_LINE, lineDisplayCode)
                putExtra(EXTRA_MINUTES_ALERT, minutesAlert)
                putExtra(EXTRA_FETCHER_SOURCES, sources.map{it.name}.toTypedArray())
                lineGtfsId?.let{ putExtra(EXTRA_LINE_GTFSID, it) }
            }
            ContextCompat.startForegroundService(context, intent)
        }
        @JvmStatic
        fun stopService(context: Context) {
            //context.stopService(Intent(context, this::class.java))
            val intent = Intent(context, ArrivalsStopNotificationService::class.java,)
            intent.action = ACTION_STOP
            context.startService(intent)
        }

    }
}