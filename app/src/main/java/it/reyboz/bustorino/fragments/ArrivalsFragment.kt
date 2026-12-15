/*
	BusTO  - Fragments components
    Copyright (C) 2018-2026 Fabio Mazza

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
package it.reyboz.bustorino.fragments

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.cardview.widget.CardView
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.loader.app.LoaderManager
import androidx.loader.content.CursorLoader
import androidx.loader.content.Loader
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.GridLayoutManager.SpanSizeLookup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import it.reyboz.bustorino.R
import it.reyboz.bustorino.adapters.PalinaAdapter
import it.reyboz.bustorino.adapters.PalinaAdapter.PalinaClickListener
import it.reyboz.bustorino.adapters.RouteAdapter
import it.reyboz.bustorino.adapters.RouteOnlyLineAdapter
import it.reyboz.bustorino.backend.*
import it.reyboz.bustorino.backend.DBStatusManager.OnDBUpdateStatusChangeListener
import it.reyboz.bustorino.backend.Passaggio.Source
import it.reyboz.bustorino.data.AppDataProvider
import it.reyboz.bustorino.data.NextGenDB
import it.reyboz.bustorino.data.UserDB
import it.reyboz.bustorino.middleware.CoroutineFavoriteAction
import it.reyboz.bustorino.services.ArrivalsStopNotificationService
import it.reyboz.bustorino.util.LinesNameSorter
import it.reyboz.bustorino.viewmodels.ArrivalsViewModel
import it.reyboz.bustorino.viewmodels.ServiceAlertsViewModel
import java.util.*


class ArrivalsFragment : ResultBaseFragment(), LoaderManager.LoaderCallbacks<Cursor> {
    private var DEBUG_TAG = DEBUG_TAG_ALL
    private lateinit var stopID: String
        //private set
    private var stopName: String? = null
    private var prefs: DBStatusManager? = null
    private var listener: OnDBUpdateStatusChangeListener? = null
    private var justCreated = false
    private var lastUpdatedPalina: Palina? = null
    private var needUpdateOnAttach = false
    private var fetchersChangeRequestPending = false

    //Views
    protected lateinit var addToFavorites: ImageButton
    protected lateinit var openInMapButton: ImageButton

    private lateinit var pinIconButton: ImageButton
    protected lateinit var arrivalsSourceTextView: TextView
    private lateinit var messageTextView: TextView
    private lateinit var preMessageTextView: TextView // this hold the "Arrivals at: " text
    protected lateinit  var arrivalsRecyclerView: RecyclerView
    private var mListAdapter: PalinaAdapter? = null

    private lateinit var resultsLayout : LinearLayout
    private lateinit var loadingMessageTextView: TextView
    private lateinit var progressBar: ProgressBar

    private lateinit var howDoesItWorkTextView: TextView
    private lateinit var hideHintButton: Button

    private lateinit var alertsCardView : CardView

    //private NestedScrollView theScrollView;
    protected lateinit var noArrivalsRecyclerView: RecyclerView
    private var noArrivalsAdapter: RouteOnlyLineAdapter? = null
    private var noArrivalsTitleView: TextView? = null
    private var layoutManager: GridLayoutManager? = null

    //private View canaryEndView;
    private var fetchers: List<ArrivalsFetcher?> =  ArrayList()
    private val arrivalsViewModel : ArrivalsViewModel by viewModels()
    private val alertsViewModel: ServiceAlertsViewModel by activityViewModels()
    private var reloadOnResume = true
    private var routesNoPassages = listOf<Route>()

    fun getStopID() = stopID

    private val palinaClickListener: PalinaClickListener = object : PalinaClickListener {
        override fun showRouteFullDirection(route: Route) {
            var routeName = route.routeLongDisplayName
            Log.d(DEBUG_TAG, "Make toast for line " + route.name)
            if (context == null) Log.e(DEBUG_TAG, "Touched on a route but Context is null")
            else if (route.destinazione == null || route.destinazione.length == 0) {
                Toast.makeText(
                    context,
                    getString(R.string.route_towards_unknown, routeName), Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    getString(R.string.route_towards_destination, routeName, route.destinazione), Toast.LENGTH_SHORT
                ).show()
            }
        }

        override fun requestShowingRoute(route: Route) {
            showRoutesInLinesFragment(route)
        }
    }

    private fun showRoutesInLinesFragment(route: Route) {
        Log.d(
            DEBUG_TAG, """Need to show line for route: gtfsID ${route.gtfsId} name ${route.name}"""
        )
        if (route.gtfsId != null) {
            mListener.openLineFromStop(route.gtfsId, stopID)
        } else {
            val gtfsID = FiveTNormalizer.getGtfsRouteID(route)
            Log.d(DEBUG_TAG, "GtfsID for route is: $gtfsID")
            mListener.openLineFromStop(gtfsID, stopID)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stopID = requireArguments().getString(KEY_STOP_ID) ?: ""
        DEBUG_TAG = DEBUG_TAG_ALL + " " + stopID

        arrivalsViewModel.setStopId(stopID)

        //this might really be null
        stopName = requireArguments().getString(KEY_STOP_NAME)
        val arrivalsFragment = this
        listener = object : OnDBUpdateStatusChangeListener {
            override fun onDBStatusChanged(updating: Boolean) {
                if (!updating) {
                    loaderManager.restartLoader(
                        loaderFavId,
                        arguments, arrivalsFragment
                    )
                } else {
                    val lm = loaderManager
                    lm.destroyLoader(loaderFavId)
                    lm.destroyLoader(loaderStopId)
                }
            }

            override fun defaultStatusValue(): Boolean {
                return true
            }
        }
        prefs = DBStatusManager(requireContext().applicationContext, listener)
        justCreated = true
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val root = inflater.inflate(R.layout.fragment_arrivals, container, false)
        messageTextView = root.findViewById(R.id.messageTextView)
        preMessageTextView = root.findViewById(R.id.arrivalsTextView)
        addToFavorites = root.findViewById(R.id.addToFavorites)
        openInMapButton = root.findViewById(R.id.openInMapButton)
        // "How does it work part"
        howDoesItWorkTextView = root.findViewById(R.id.howDoesItWorkTextView)
        hideHintButton = root.findViewById(R.id.hideHintButton)
        //TODO: Hide this layout at the beginning, show it later
        resultsLayout  = root.findViewById(R.id.resultsLayout)
        loadingMessageTextView = root.findViewById(R.id.loadingMessageTextView)
        progressBar = root.findViewById(R.id.circularProgressBar)
        alertsCardView = root.findViewById(R.id.alertsCardView)

        hideHintButton.setOnClickListener { v: View? -> this.onHideHint(v) }

        //theScrollView = root.findViewById(R.id.arrivalsScrollView);
        // recyclerview holding the arrival times
        arrivalsRecyclerView = root.findViewById(R.id.arrivalsRecyclerView)
        val manager = LinearLayoutManager(context)
        arrivalsRecyclerView.setLayoutManager(manager)
        val mDividerItemDecoration = DividerItemDecoration(
            arrivalsRecyclerView.context,
            manager.orientation
        )
        arrivalsRecyclerView.addItemDecoration(mDividerItemDecoration)
        arrivalsSourceTextView = root.findViewById(R.id.timesSourceTextView)
        arrivalsSourceTextView.setOnLongClickListener { view: View? ->
            if (!fetchersChangeRequestPending) {
                rotateFetchers()
                //Show we are changing provider
                arrivalsSourceTextView.setText(R.string.arrival_source_changing)

                requestArrivalsForTheFragment()
                fetchersChangeRequestPending = true
                return@setOnLongClickListener true
            }
            false
        }
        arrivalsSourceTextView.setOnClickListener(View.OnClickListener { view: View? ->
            Toast.makeText(
                context, R.string.change_arrivals_source_message, Toast.LENGTH_SHORT
            )
                .show()
        })
        //Button
        addToFavorites.setClickable(true)
        addToFavorites.setOnClickListener(View.OnClickListener { v: View? ->
            // add/remove the stop in the favorites
            toggleStopFavorites()
        })

        val displayName = requireArguments().getString(STOP_TITLE)
        if (displayName != null) setTextViewMessage(
            String.format(
                getString(R.string.passages_fill), displayName
            )
        )


        val probablemessage = requireArguments().getString(MESSAGE_TEXT_VIEW)
        if (probablemessage != null) {
            //Log.d("BusTO fragment " + this.getTag(), "We have a possible message here in the savedInstaceState: " + probablemessage);
            messageTextView.setText(probablemessage)
            messageTextView.setVisibility(View.VISIBLE)
        }
        //no arrivals stuff
        noArrivalsRecyclerView = root.findViewById(R.id.noArrivalsRecyclerView)
        /*layoutManager = GridLayoutManager(context, 60)
        layoutManager!!.spanSizeLookup = object : SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                return 12
            }
        }

         */
        noArrivalsRecyclerView.setLayoutManager(getFlexLayoutManager(requireContext()))
        noArrivalsTitleView = root.findViewById(R.id.noArrivalsMessageTextView)

        //canaryEndView = root.findViewById(R.id.canaryEndView);

        /*String sourcesTextViewData = getArguments().getString(SOURCES_TEXT);
        if (sourcesTextViewData!=null){
            timesSourceTextView.setText(sourcesTextViewData);
        }*/
        //need to do this when we recreate the fragment but we haven't updated the arrival times
        val tentPalina = arrivalsViewModel.palinaToShow.value
        if(lastUpdatedPalina == null && tentPalina != null) {
            //this updates lastUpdatedPalina and also shows the arrival source
            updateFragmentData(tentPalina)

        }
        pinIconButton = root.findViewById<ImageButton>(R.id.pinIconButton)
        pinIconButton.setOnClickListener {
            if(arrivalsViewModel.isPalinaPinned.value!!) {
                requireContext().startService(
                    Intent(context, ArrivalsStopNotificationService::class.java).setAction(
                        ArrivalsStopNotificationService.ACTION_STOP)
                )
            } else if(arrivalsViewModel.getStopID()!=null){
                ArrivalsStopNotificationService.startService(requireContext(), arrivalsViewModel.getStopID()!!,
                    arrayOf(arrivalsViewModel.sourcesLiveData.value!!))
            }
        }
        //lastUpdatedPalina?.let { showArrivalsSources(it) }
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)


        arrivalsViewModel.arrivalsRequestRunningLiveData.observe(viewLifecycleOwner, { running ->
            //UI CHANGES TO APPLY WHEN THE REQUEST IS RUNNING
            mListener.toggleSpinner(running)

            if(running){
                //different way of setting this flag
                if(lastUpdatedPalina == null || lastUpdatedPalina?.totalNumberOfPassages==0) {
                    showLoadingMessageForFirstTime()
                }
            } else{
                //stopped running, we can show the palina
                //val uname = lastUpdatedPalina?.stopDisplayName
                if (lastUpdatedPalina == null || lastUpdatedPalina?.numRoutesWithArrivals == 0) {
                    //no passages and result is not valid
                    setUIForNoStopFound()
                }
            }
        })

        arrivalsViewModel.palinaToShow.observe(viewLifecycleOwner){
            Log.d(DEBUG_TAG, "New result palina observed, has coords: ${it.hasCoords()}, title ${it?.stopDisplayName}, number of passages: ${it.totalNumberOfPassages}")

            val palinaIsValid = it!=null && (it.totalNumberOfPassages>0 || it.stopDisplayName!=null)
            if (palinaIsValid){
                updateFragmentData(it)
            }
            if(arrivalsViewModel.arrivalsRequestRunningLiveData.value ==false) {
                //finished loading
                if (palinaIsValid) {
                    //the result is true
                    hideLoadingMessageAndShowResults()
                } else {
                    setUIForNoStopFound()
                }
            }

        }
        // this is only for the progress
        arrivalsViewModel.sourcesLiveData.observe(viewLifecycleOwner){
            Log.d(DEBUG_TAG, "Using arrivals source: $it")
            val srcString = getDisplayArrivalsSource(it,requireContext())
            loadingMessageTextView.text = getString(R.string.searching_arrivals_fmt, srcString)
        }

        arrivalsViewModel.resultLiveData.observe(viewLifecycleOwner){res ->
            val src = arrivalsViewModel.sourcesLiveData.value
            when (res) {
                Fetcher.Result.OK -> {}
                Fetcher.Result.CLIENT_OFFLINE -> showFetcherMessage(R.string.network_error, src)
                Fetcher.Result.SERVER_ERROR -> {
                    if (utils.isConnected(context)) {
                        showFetcherMessage(R.string.parsing_error, src)
                    } else {
                        showFetcherMessage(R.string.network_error, src)
                    }
                    showFetcherMessage(R.string.internal_error,src)
                }

                Fetcher.Result.PARSER_ERROR -> showFetcherMessage(R.string.internal_error, src)
                Fetcher.Result.QUERY_TOO_SHORT -> showFetcherMessage(R.string.query_too_short, src)
                Fetcher.Result.EMPTY_RESULT_SET -> showFetcherMessage(R.string.no_arrivals_stop, src)

                Fetcher.Result.NOT_FOUND -> showFetcherMessage(R.string.no_bus_stop_have_this_name, src)
                else -> showFetcherMessage(R.string.internal_error, src)
            }
        }
        arrivalsViewModel.stopInFavorites.observe(viewLifecycleOwner, { isFavorite ->
            updateStarIcon(isFavorite)
        })

        alertsViewModel.alertsByStopLiveData.observe(viewLifecycleOwner) { alerts ->
            if(alerts!=null && alerts.isNotEmpty()){
                        alertsCardView.visibility = View.VISIBLE
                        alertsCardView.setOnClickListener {
                             AlertsDialogFragment.newInstanceForStop(stopID).show(parentFragmentManager, "AlertsDialogStop$stopID")
                         }
                } else{
                      alertsCardView.visibility = View.GONE
                  }
        }
        arrivalsViewModel.isPalinaPinned.observe(viewLifecycleOwner, { isPalinaPinned ->
            if(isPalinaPinned)
                pinIconButton.setImageResource(R.drawable.pin_angle_filled)
            else
                pinIconButton.setImageResource(R.drawable.pin_angle)
        })
    }

    private fun showShortToast(id: Int) = showToastMessage(id,true)

    private fun showFetcherMessage(id: Int, source: Source?){
        val srcString = source?.let{ getDisplayArrivalsSource(it,requireContext())}
        if (srcString!=null){
            Toast.makeText(requireContext(), id, Toast.LENGTH_SHORT).show()
        } else{
            val message = getString(id)

            Toast.makeText(requireContext(), "$srcString : $message", Toast.LENGTH_SHORT).show()
        }
    }

    /*private fun changeUIFirstSearchActive(yes: Boolean){
        if(yes){
            resultsLayout.visibility = View.GONE
            progressBar.visibility = View.VISIBLE
            loadingMessageTextView.visibility = View.VISIBLE
        } else{
            resultsLayout.visibility = View.VISIBLE
            progressBar.visibility = View.GONE
            loadingMessageTextView.visibility = View.GONE
        }
    }

     */
    private fun showLoadingMessageForFirstTime(){
        resultsLayout.visibility = View.GONE
        progressBar.visibility = View.VISIBLE
        loadingMessageTextView.visibility = View.VISIBLE
    }
    private fun hideLoadingMessageAndShowResults(){
        resultsLayout.visibility = View.VISIBLE
        progressBar.visibility = View.GONE
        loadingMessageTextView.visibility = View.GONE
    }

    private fun setUIForNoStopFound(){
        progressBar.visibility=View.INVISIBLE
        // Avoid showing this ugly message if we have found the stop, clearly it exists but GTT doesn't provide arrival times
        if (stopName==null)
            loadingMessageTextView.text = getString(R.string.no_bus_stop_have_this_name)
        else
            loadingMessageTextView.text = getString(R.string.no_arrivals_stop)
    }



    override fun onResume() {
        super.onResume()
        val loaderManager = loaderManager
        Log.d(DEBUG_TAG, "OnResume, justCreated $justCreated, lastUpdatedPalina is: $lastUpdatedPalina")

        mListener.readyGUIfor(FragmentKind.ARRIVALS)

        //fix bug when the list adapter is null
        mListAdapter?.let { resetListAdapter(it) }
        if (noArrivalsAdapter != null) {
            noArrivalsRecyclerView.adapter = noArrivalsAdapter
        }

        if (stopID.isNotEmpty()) {
            if (!justCreated) {
                fetchers = utils.getDefaultArrivalsFetchers(context)
                adjustFetchersToSource()

                if (reloadOnResume) requestArrivalsForTheFragment() //mListener.requestArrivalsForStopID(stopID)
            } else {
                //start first search
                requestArrivalsForTheFragment()
                showLoadingMessageForFirstTime()
                justCreated = false
            }
            //start the loader
            if (prefs!!.isDBUpdating(true)) {
                prefs!!.registerListener()
            } else {
                Log.d(DEBUG_TAG, "Restarting loader for stop")
                loaderManager.restartLoader(
                    loaderFavId,
                    arguments, this
                )
            }
            updateMessage()
        }

        if (ScreenBaseFragment.getOption(requireContext(), OPTION_SHOW_LEGEND, true)) {
            showHints()
        }
    }


    override fun onStart() {
        super.onStart()
        if (needUpdateOnAttach) {
            updateFragmentData(null)
            needUpdateOnAttach = false
        } else{
            updateFragmentData(lastUpdatedPalina ?: Palina(stopID))
        }
    }

    override fun onPause() {
        if (listener != null) prefs!!.unregisterListener()
        super.onPause()
        val loaderManager = loaderManager
        Log.d(DEBUG_TAG, "onPause, have running loaders: " + loaderManager.hasRunningLoaders())
        loaderManager.destroyLoader(loaderFavId)
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)

        //get fetchers
        fetchers = utils.getDefaultArrivalsFetchers(context)
    }

    fun reloadsOnResume(): Boolean {
        return reloadOnResume
    }

    fun setReloadOnResume(reloadOnResume: Boolean) {
        this.reloadOnResume = reloadOnResume
    }

    // HINT "HOW TO USE"
    private fun showHints() {
        howDoesItWorkTextView.visibility = View.VISIBLE
        hideHintButton.visibility = View.VISIBLE
        //actionHelpMenuItem.setVisible(false);
    }

    private fun hideHints() {
        howDoesItWorkTextView.visibility = View.GONE
        hideHintButton.visibility = View.GONE
        //actionHelpMenuItem.setVisible(true);
    }

    fun onHideHint(v: View?) {
        hideHints()
        setOption(requireContext(), OPTION_SHOW_LEGEND, false)
    }

    fun getCurrentFetchersAsArray(): Array<out ArrivalsFetcher?> {
        val r= fetchers.toTypedArray()
            //?: emptyArray<ArrivalsFetcher>()
        return r
    }

    private fun rotateFetchers() {
        Log.d(DEBUG_TAG, "Rotating fetchers, before: $fetchers")
        fetchers?.let { Collections.rotate(it, -1) }
        Log.d(DEBUG_TAG, "Rotating fetchers, afterwards: $fetchers")
    }


    /**
     * Update the UI with the new data
     * @param p the full Palina
     */
    fun updateFragmentData(p: Palina?) {
        if (p != null) {
            lastUpdatedPalina = p
            //set the gtfsID for the alerts
            if(isAdded){
                //alertsViewModel.setStopFilter(p)
            } else{
                Log.w(DEBUG_TAG, "Cannot filter alerts for palina $p, the fragment is not added")
            }
        }


        if (!isAdded) {
            //defer update at next show
            if (p == null) Log.w(DEBUG_TAG, "Asked to update the data, but we're not attached and the data is null")
            else needUpdateOnAttach = true
        } else {
            //set title
            if(stopName==null && p?.stopDisplayName != null){
                stopName = p.stopDisplayName
                updateMessage()
            }

            val adapter = PalinaAdapter(context, lastUpdatedPalina, palinaClickListener, true)
            p?.let {
                //only update the sources if we have actual passaggi
                if (arrivalsViewModel.arrivalsRequestRunningLiveData.value == false)
                    showArrivalsSources(lastUpdatedPalina!!)
            }
            resetListAdapter(adapter)
            lastUpdatedPalina?.let{ pal ->
                openInMapButton.setOnClickListener {
                    if (pal.hasCoords())
                        mListener.showMapCenteredOnStop(pal)
                }
            }


            val routesWithNoPassages = lastUpdatedPalina!!.routesWithNoPassages
            if (routesWithNoPassages.isEmpty()) {
                //hide the views if there are no empty routes
                noArrivalsRecyclerView.visibility = View.GONE
                noArrivalsTitleView!!.visibility = View.GONE
            } else {
                val sorter = LinesNameSorter()

                this.routesNoPassages = routesWithNoPassages.sortedWith{ r1, r2 ->  sorter.compare(r1.displayCode, r2.displayCode) }
                noArrivalsAdapter = RouteOnlyLineAdapter(routesNoPassages.map{r->r.displayCode}, ){ idx,_ ->
                    val route = routesNoPassages[idx]
                    showRoutesInLinesFragment(route)

                }
                noArrivalsRecyclerView.adapter = noArrivalsAdapter

                noArrivalsRecyclerView.visibility = View.VISIBLE
                noArrivalsTitleView!!.visibility = View.VISIBLE
            }


            //canaryEndView.setVisibility(View.VISIBLE);
            //check if canaryEndView is visible
            //boolean isCanaryVisibile = ViewUtils.Companion.isViewPartiallyVisibleInScroll(canaryEndView, theScrollView);
            //Log.d(DEBUG_TAG, "Canary view fully visibile: "+isCanaryVisibile);
        }
    }




    /**
     * Set the message of the arrival times source
     * @param p Palina with the arrival times
     */
    protected fun showArrivalsSources(p: Palina) {
        val source = p.passaggiSourceIfAny
        val source_txt = getDisplayArrivalsSource(source, requireContext())
        //
        val updatedFetchers = adjustFetchersToSource(source)
        if (!updatedFetchers) Log.w(DEBUG_TAG, "Tried to update the source fetcher but it didn't work")
        val base_message = getString(R.string.times_source_fmt, source_txt)
        arrivalsSourceTextView.text = base_message
        arrivalsSourceTextView.visibility = View.VISIBLE

        if (p.totalNumberOfPassages > 0) {
            arrivalsSourceTextView.visibility = View.VISIBLE
        } else {
            arrivalsSourceTextView.visibility = View.INVISIBLE
        }
        fetchersChangeRequestPending = false
    }

    protected fun adjustFetchersToSource(source: Source?): Boolean {
        if (source == null) return false
        var count = 0
        if (source != Source.UNDETERMINED) while (source != fetchers[0]!!.sourceForFetcher && count < 200) {
            //we need to update the fetcher that is requested
            rotateFetchers()
            count++
        }
        return count < 200
    }

    protected fun adjustFetchersToSource(): Boolean {
        if (lastUpdatedPalina == null) return false
        val source = lastUpdatedPalina!!.passaggiSourceIfAny
        return adjustFetchersToSource(source)
    }

    /**
     * Update the stop title in the fragment
     */
    private fun updateMessage() {
        var message = ""
        if (stopName != null && !stopName!!.isEmpty()) {
            message = ("$stopID - $stopName")
        } else if (stopID != null) {
            message = stopID
        } else {
            Log.e("ArrivalsFragm$tag", "NO ID FOR THIS FRAGMENT - something went horribly wrong")
        }
        if (message.isNotEmpty()) {
            //setTextViewMessage(getString(R.string.passages_fill, message))
           setTextViewMessage(message)
        }
    }

    /**
     * Set the message textView
     * @param message the whole message to write in the textView
     */
    fun setTextViewMessage(message: String?) {
        messageTextView.text = message
        messageTextView.visibility = View.VISIBLE
    }

    //TODO: Remove all this loader stuff
    override fun onCreateLoader(id: Int, p1: Bundle?): Loader<Cursor> {
        val args = arguments
        //if (args?.getString(KEY_STOP_ID) == null) throw
        val stopID = args?.getString(KEY_STOP_ID) ?: ""
        val builder = AppDataProvider.getUriBuilderToComplete()
        val cl: CursorLoader
        when (id) {
            loaderFavId -> {
                builder.appendPath("favorites").appendPath(stopID)
                cl = CursorLoader(requireContext(), builder.build(), UserDB.FAVORITES_COLUMNS_ARRAY, null, null, null)
            }

            loaderStopId -> {
                builder.appendPath("stop").appendPath(stopID)
                cl = CursorLoader(
                    requireContext(), builder.build(), arrayOf(NextGenDB.Contract.StopsTable.COL_NAME),
                    null, null, null
                )
            }

            else -> {
                cl = CursorLoader(requireContext(), builder.build(), null, null,null,null)
                Log.d(DEBUG_TAG, "This is probably going to crash")
            }
        }
        cl.setUpdateThrottle(500)
        return cl
    }

    override fun onLoadFinished(loader: Loader<Cursor>, data: Cursor) {
        /*
        when (loader.id) {
            loaderFavId -> {
                val colUserName = data.getColumnIndex(UserDB.FAVORITES_COLUMNS_ARRAY[1])
                if (data.count > 0) {
                    // IT'S IN FAVORITES
                    data.moveToFirst()
                    val probableName = data.getString(colUserName)
                    stopIsInFavorites = true
                    if (probableName != null && !probableName.isEmpty()) stopName = probableName //set the stop

                    //update the message in the textview
                    updateMessage()
                } else {
                    stopIsInFavorites = false
                }
                updateStarIcon()

                if (stopName == null) {
                    //stop is not inside the favorites and wasn't provided
                    Log.d("ArrivalsFragment$tag", "Stop wasn't in the favorites and has no name, looking in the DB")
                    loaderManager.restartLoader(
                        loaderStopId,
                        arguments, this
                    )
                }
            }

            loaderStopId -> if (data.count > 0) {
                data.moveToFirst()
                val index = data.getColumnIndex(
                    NextGenDB.Contract.StopsTable.COL_NAME
                )
                if (index == -1) {
                    Log.e(DEBUG_TAG, "Index is -1, column not present. App may explode now...")
                }
                stopName = data.getString(index)
                updateMessage()
            } else {
                Log.w("ArrivalsFragment$tag", "Stop is not inside the database... CLOISTER BELL")
            }


        }

         */
    }



    override fun onLoaderReset(loader: Loader<Cursor>) {
        //NOTHING TO DO
    }

    protected fun resetListAdapter(adapter: PalinaAdapter) {
        mListAdapter = adapter
        arrivalsRecyclerView.adapter = adapter
        arrivalsRecyclerView.visibility = View.VISIBLE
    }

    fun toggleStopFavorites() {
        val stop: Stop? = lastUpdatedPalina
        if (stop != null) {
            // toggle the status in background
            CoroutineFavoriteAction(requireContext().applicationContext, CoroutineFavoriteAction.Action.TOGGLE){

            }.execute(stop)


            } else {
            // this case have no sense, but just immediately update the favorite icon
            //updateStarIconFromLastBusStop(true)
                Log.d(DEBUG_TAG, "Stop is null!")
        }
    }
    /*
    /**
     * Update the star "Add to favorite" icon
     */
    fun updateStarIconFromLastBusStop(toggleDone: Boolean) {
        stopIsInFavorites = if (stopIsInFavorites) !toggleDone
        else toggleDone

        updateStarIcon()
    }

     */

    /**
     * Update the star icon according to `stopIsInFavorites`
     */
    fun updateStarIcon(stopIsInFavorites: Boolean) {
        // no favorites no party!

        // check if there is a last Stop

        if (stopID.isEmpty()) {
            addToFavorites.visibility = View.INVISIBLE
        } else {
            // filled or outline?
            if (stopIsInFavorites) {
                addToFavorites.setImageResource(R.drawable.ic_star_filled)
            } else {
                addToFavorites.setImageResource(R.drawable.ic_star_outline)
            }

            addToFavorites.visibility = View.VISIBLE
        }
    }

    override fun onDestroyView() {
        //arrivalsRecyclerView = null
        if (arguments != null) {
            requireArguments().putString(SOURCES_TEXT, arrivalsSourceTextView.text.toString())
            requireArguments().putString(MESSAGE_TEXT_VIEW, messageTextView.text.toString())
        }
        super.onDestroyView()
    }

    override fun getBaseViewForSnackBar(): View? {
        return null
    }

    fun isFragmentForTheSameStop(stopID: String) : Boolean{
        return if (tag != null) tag == getFragmentTag(stopID)
        else false
    }

    fun isFragmentForTheSameStop(p: Palina): Boolean {
        return isFragmentForTheSameStop(p.ID)
    }


    /**
     * Request arrivals in the fragment
     */
    fun requestArrivalsForTheFragment(){

        // Run with previous fetchers

        context?.let {
            mListener.toggleSpinner(true)
            val fetcherSources = fetchers.map { f-> f?.sourceForFetcher?.name ?: "" }
            //val workRequest = ArrivalsWorker.buildWorkRequest(stopID, fetcherSources.toTypedArray())
            //val workManager = WorkManager.getInstance(it)

            //workManager.enqueueUniqueWork(getArrivalsWorkID(stopID), ExistingWorkPolicy.REPLACE, workRequest)

            arrivalsViewModel.requestArrivalsForStop(stopID,fetcherSources.toTypedArray())

            //prepareGUIForArrivals();
            //new AsyncArrivalsSearcher(fragmentHelper,fetchers, getContext()).execute(ID);
            Log.d(DEBUG_TAG, "Started search for arrivals of stop $stopID")
        }
    }

    companion object {
        private const val OPTION_SHOW_LEGEND = "show_legend"
        private const val KEY_STOP_ID = "stopid"
        private const val KEY_STOP_NAME = "stopname"
        private const val DEBUG_TAG_ALL = "BUSTOArrivalsFragment"
        private const val loaderFavId = 2
        private const val loaderStopId = 1
        const val STOP_TITLE: String = "messageExtra"
        private const val SOURCES_TEXT = "sources_textview_message"

        @JvmStatic
        @JvmOverloads
        fun newInstance(stopID: String, stopName: String? = null): ArrivalsFragment {
            val fragment = ArrivalsFragment()
            val args = Bundle()
            args.putString(KEY_STOP_ID, stopID)
            //parameter for ResultListFragmentrequestArrivalsForStopID
            //args.putSerializable(LIST_TYPE,FragmentKind.ARRIVALS);
            if (stopName != null) {
                args.putString(KEY_STOP_NAME, stopName)
            }
            fragment.arguments = args
            return fragment
        }


            //return "palina_" + p.ID

        @JvmStatic
        fun getFragmentTag(stopID: String) = "palina_$stopID"
        @JvmStatic
        fun getFragmentTag(p: Palina) = getFragmentTag(p.ID)

        @JvmStatic
        fun getArrivalsWorkID(stopID: String) = "arrivals_search_$stopID"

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
