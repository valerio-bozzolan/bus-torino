package it.reyboz.bustorino.viewmodels

import android.content.Context
import android.util.Log
import it.reyboz.bustorino.R
import it.reyboz.bustorino.backend.ArrivalsFetcher
import it.reyboz.bustorino.backend.ArrivalsFetcherContext
import it.reyboz.bustorino.backend.Fetcher
import it.reyboz.bustorino.backend.FiveTAPIFetcher
import it.reyboz.bustorino.backend.Palina
import it.reyboz.bustorino.backend.Passaggio
import it.reyboz.bustorino.backend.Passaggio.Source
import it.reyboz.bustorino.backend.mato.FetcherReqResult
import it.reyboz.bustorino.backend.mato.MatoAPIFetcher
import it.reyboz.bustorino.data.NextGenDB
import it.reyboz.bustorino.middleware.RecursionHelper
import it.reyboz.bustorino.viewmodels.ArrivalsViewModel.Companion.getFetcherFromStrSource
import java.util.concurrent.atomic.AtomicReference

class ArrivalsRepository(private val appContext: Context) {

    interface Listener {
        fun onFetcherStarted(source: Passaggio.Source) {}
        fun onFetcherResult(result: Fetcher.Result) {}
    }

    /**
     * Run arrivals request for stop id with the specified fetchers
     * DO NOT RUN ON MAIN THREAD
     */
    fun fetchArrivals(
        stopId: String,
        fetchers: List<ArrivalsFetcher>,
        listener: Listener? = null
    ): FetcherReqResult<Palina?> {
        val recursionHelper = RecursionHelper(fetchers.toTypedArray())
        var resultPalina : Palina? = null

        val stringBuilder = StringBuilder()
        for (f in fetchers) {
            stringBuilder.append("")
            stringBuilder.append(f.javaClass.simpleName)
            stringBuilder.append("; ")
        }
        Log.d(ArrivalsViewModel.DEBUG_TAG, "Using fetchers: $stringBuilder")

        val resultRef = AtomicReference<Fetcher.Result>()

        while (recursionHelper.valid()) {

            val fetcher = recursionHelper.getAndMoveForward()

            //sourcesLiveData.postValue(fetcher.sourceForFetcher)
            listener?.onFetcherStarted(fetcher.sourceForFetcher)


            if (fetcher is ArrivalsFetcherContext) {
                fetcher.setContext(appContext)
            }
            Log.d(ArrivalsViewModel.DEBUG_TAG, "Using the ArrivalsFetcher: ${fetcher.javaClass}")

            // Verifica se è un fetcher per MetroStop da saltare
            try {
                if (fetcher is FiveTAPIFetcher && stopId.toInt() >= 8200) {
                    continue
                }
            } catch (ex: NumberFormatException) {
                Log.e(ArrivalsViewModel.DEBUG_TAG, "The stop number is not a valid integer, expect failures")
            }

            // Legge i tempi di arrivo
            val palina = fetcher.ReadArrivalTimesAll(stopId, resultRef)

            Log.d(ArrivalsViewModel.DEBUG_TAG, "Arrivals fetcher: $fetcher\n\tProgress: ${resultRef.get()}")


            // Gestione del FiveTAPIFetcher per ottenere le direzioni
            if (fetcher is FiveTAPIFetcher) {
                val branchResultRef = AtomicReference<Fetcher.Result>()
                val branches = fetcher.getDirectionsForStop(stopId, branchResultRef)
                Log.d(ArrivalsViewModel.DEBUG_TAG, "FiveTArrivals fetcher: $fetcher\n\tDetails req: ${branchResultRef.get()}")

                if (branchResultRef.get() == Fetcher.Result.OK) {
                    palina.addInfoFromRoutes(branches)

                    // Inserisce i dati nel database
                    //modify the DB in another coroutine in the background
                    NextGenDB.insertBranchesIntoDB(appContext,branches)

                } else {
                    resultRef.set(Fetcher.Result.NOT_FOUND)
                }
            }

            // Unisce percorsi duplicati
            palina.mergeDuplicateRoutes(0)

            if (resultRef.get() == Fetcher.Result.OK && palina.getTotalNumberOfPassages() == 0) {
                resultRef.set(Fetcher.Result.EMPTY_RESULT_SET)
                Log.d(ArrivalsViewModel.DEBUG_TAG, "Setting empty results")
            }
            //reportProgress
            //resultLiveData.postValue(resultRef.get())
            listener?.onFetcherResult(resultRef.get())

            // Se è un MatoAPIFetcher con risultati validi, salviamo i dati
            if (resultPalina == null && fetcher is MatoAPIFetcher && palina.queryAllRoutes().size > 0) {
                resultPalina = palina
            }

            // Se abbiamo un risultato OK, restituiamo la palina
            if (resultRef.get() == Fetcher.Result.OK) {
                //setResultAndPalinaFromFetchers(palina, Fetcher.Result.OK)

                return FetcherReqResult(palina, Fetcher.Result.OK)
            }
            //end Fetchers loop
        }
        return FetcherReqResult(resultPalina, resultRef.get())
    }

    companion object {
        private const val DEBUG_TAG = "BusTO-ArrivalsRepo"

        @JvmStatic
        fun constructFetchersFromStrList(sources: Array<String>): List<ArrivalsFetcher>{
            val fetchers = mutableListOf<ArrivalsFetcher>()
            for(s in sources){
                val fe = getFetcherFromStrSource(s)
                if(fe!=null){
                    fetchers.add(fe)
                } else{
                    Log.d(ArrivalsViewModel.DEBUG_TAG, "Cannot convert fetcher source $s to a fetcher")
                }
            }

            return fetchers
        }

        @JvmStatic
        fun getDisplayArrivalsSource(source: Source, context: Context): String{
            return when (source) {
                Source.GTTJSON -> context.getString(R.string.gttjsonfetcher)
                Source.FiveTAPI -> context.getString(R.string.fivetapifetcher)
                Source.FiveTScraper -> context.getString(R.string.fivetscraper)
                Source.MatoAPI -> context.getString(R.string.source_mato)
                Source.UNDETERMINED ->                 //Don't show the view
                    context.getString(R.string.undetermined_source)

            }
        }
    }
}