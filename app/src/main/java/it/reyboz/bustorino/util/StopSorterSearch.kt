package it.reyboz.bustorino.util

import android.util.Log
import it.reyboz.bustorino.backend.Stop

class StopSorterSearch(val searchById: Boolean): Comparator<Stop> {
    override fun compare(s0: Stop?, s1: Stop?): Int {
        if (s0 ==null) {
            if (s1 != null) return 1
            else return 0
        }
        else if(s1 == null){
            //s0 is not null
            return -1
        }
        if(s0.location==null){
            if(s1.location != null) return 1
        } else if(s1.location==null) return -1

        if(searchById){
            val g1 = s0.gtfsID
            val g2 = s1.gtfsID
            if(g1!=null && g2!=null){
                try {
                    val c0 = g1.split(":").get(1).toInt()
                    val c1 = g2.split(":").get(1).toInt()

                    return c0 - c1
                } catch (e: NumberFormatException) {
                    Log.w(DEBUG_TAG,"Tried comparing stop gtfs ID but it is not numeric: ${s0.gtfsID} <-> ${s1.gtfsID}")
                }
            }

            val lenDiff = s0.ID.length - s1.ID.length
            if (lenDiff != 0) return lenDiff
            //second criterion
            try {
                val diff = s0.ID.toInt() - s1.ID.toInt()
                return diff
            } catch (e: NumberFormatException) {
                Log.e(DEBUG_TAG, "Cannot convert stop ID to Int: ", e)
                return -1 * (s0.numRoutesStopping - s1.numRoutesStopping)
            }


        } else{
            //TODO: Improve probably the sorting with the name case
            return -1*(s0.numRoutesStopping - s1.numRoutesStopping)
        }
    }

    companion object{
        private const val DEBUG_TAG = "BusTO-StopSorterSearch"
    }
}