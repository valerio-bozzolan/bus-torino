/*
	BusTO (backend components)
    Copyright (C) 2016 Ludovico Pavesi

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
package it.reyboz.bustorino.adapters;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.core.content.res.ResourcesCompat;
import androidx.preference.PreferenceManager;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.os.Build;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.*;

import androidx.recyclerview.widget.RecyclerView;
import it.reyboz.bustorino.R;
import it.reyboz.bustorino.backend.Palina;
import it.reyboz.bustorino.backend.Passaggio;
import it.reyboz.bustorino.backend.Route;
import it.reyboz.bustorino.backend.utils;
import it.reyboz.bustorino.util.PassaggiSorter;
import it.reyboz.bustorino.util.RouteSorterByArrivalTime;

/**
 * This once was a ListView Adapter for BusLine[].
 *
 * Thanks to Framentos developers for the guide:
 * http://www.framentos.com/en/android-tutorial/2012/07/16/listview-in-android-using-custom-listadapter-and-viewcache/#
 *
 * @author Valerio Bozzolan
 * @author Ludovico Pavesi
 * @author Fabio Mazza
 */
public class PalinaAdapter extends RecyclerView.Adapter<PalinaAdapter.PalinaViewHolder> implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final int ROW_LAYOUT = R.layout.entry_bus_line_passage;
    private static final int metroBg = R.drawable.route_background_metro;
    private static final int busBg = R.drawable.route_background_bus;
    private static final int extraurbanoBg = R.drawable.route_background_bus_long_distance;

    private static final int busIcon = R.drawable.ic_bus;
    private static final int trainIcon = R.drawable.ic_subway_filled;
    private static final int tramIcon = R.drawable.ic_tram_filled_24;

    private final String KEY_CAPITALIZE;
    private Capitalize capit;

    private final List<Route> mRoutes;
    private final PalinaClickListener mRouteListener;

    @NonNull
    @Override
    public PalinaViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(ROW_LAYOUT, parent, false);
        return new PalinaViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull PalinaViewHolder vh, int position) {
        final Route route = mRoutes.get(position);
        final Context con = vh.itemView.getContext();
        final Resources res = con.getResources();

        vh.routeIDTextView.setText(route.getDisplayCode());
        vh.routeCard.setOnClickListener(view -> mRouteListener.requestShowingRoute(route));

        // Clicking anywhere on the row shows a popup menu
        vh.itemView.setOnClickListener(view ->
                openPopupMenuDetails(con,view, route)
        ); //vh.rowRouteDestination.getVisibility() == View.VISIBLE ? vh.rowRouteDestination : vh.itemView

        if(route.destinazione==null || route.destinazione.length() == 0) {
            vh.rowRouteDestination.setVisibility(View.GONE);
            // move around the route timetable
            final ViewGroup.MarginLayoutParams pars = (ViewGroup.MarginLayoutParams) vh.rowRouteTimetable.getLayoutParams();
            if (pars!=null){
                pars.topMargin = 16;
                if(Build.VERSION.SDK_INT >= 17)
                    pars.setMarginStart(20);
                pars.leftMargin = 20;
            }
        } else {
            // View Holder Pattern(R) renders each element from a previous one: if the other one had an invisible rowRouteDestination, we need to make it visible.
            vh.rowRouteDestination.setVisibility(View.VISIBLE);
            String dest = route.destinazione;
            switch (capit){
                case ALL:
                    dest = route.destinazione.toUpperCase(Locale.ROOT);
                    break;
                case FIRST:
                    dest = utils.toTitleCase(route.destinazione, true);
                    break;
                case DO_NOTHING:
                default:

            }
            vh.rowRouteDestination.setText(dest);
        }
        Drawable drawable = null;
        final var resources = con.getResources();
        switch (route.type) {
            //UNKNOWN = BUS for the moment
            case UNKNOWN:
            case BUS:
            default:
                // convertView could contain another background, reset it
                //vh.rowStopIcon.setBackgroundResource(busBg);
                //drawable = ResourcesCompat.getDrawable(con.getResources(), busIcon, con.getTheme());
                //vh.rowRouteDestination.setCompoundDrawablesWithIntrinsicBounds(busIcon, 0, 0, 0);
                vh.busIcon.setImageDrawable(ResourcesCompat.getDrawable(resources, busIcon, con.getTheme()));
                break;
            case LONG_DISTANCE_BUS:
                //vh.rowStopIcon.setBackgroundResource(extraurbanoBg);
                vh.routeCard.setCardBackgroundColor(ResourcesCompat.getColor(res, R.color.extraurban_bus_bg, null));
                vh.busIcon.setImageDrawable(ResourcesCompat.getDrawable(resources, busIcon, con.getTheme()));
                break;
            case METRO:
                //vh.rowStopIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                //vh.rowStopIcon.setBackgroundResource(metroBg);
                vh.routeIDTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                vh.routeCard.setCardBackgroundColor(ResourcesCompat.getColor(res, R.color.metro_bg, null));
               // vh.rowRouteDestination.setCompoundDrawablesWithIntrinsicBounds(trainIcon, 0, 0, 0);
                vh.busIcon.setImageDrawable(ResourcesCompat.getDrawable(resources, trainIcon, con.getTheme()));
                break;
            case RAILWAY:
                //vh.rowStopIcon.setBackgroundResource(busBg);
                //vh.rowRouteDestination.setCompoundDrawablesWithIntrinsicBounds(trainIcon, 0, 0, 0);
                vh.busIcon.setImageDrawable(ResourcesCompat.getDrawable(resources, trainIcon, con.getTheme()));
                break;
            case TRAM: // never used but whatever.
                //vh.rowStopIcon.setBackgroundResource(busBg);
                drawable = ResourcesCompat.getDrawable(resources, trainIcon, con.getTheme());
                assert drawable != null;
                drawable.setTint(resources.getColor(R.color.black_icon_text, con.getTheme()) );
                //vh.rowRouteDestination.setCompoundDrawablesWithIntrinsicBounds(tramIcon, 0, 0, 0);
                vh.busIcon.setImageDrawable(ResourcesCompat.getDrawable(resources, tramIcon, con.getTheme()));

                break;
        }

        List<Passaggio> passaggi = route.passaggi;
        //TODO: Sort the passaggi with realtime first if source is GTTJSONFetcher
        if(passaggi.size() == 0) {
            vh.rowRouteTimetable.setText(R.string.no_passages);

        } else {
            vh.rowRouteTimetable.setText(route.getPassaggiToString());
        }

    }

    @Override
    public int getItemCount() {
        return mRoutes.size();
    }

    //private static final int cityIcon = R.drawable.city;

    // hey look, a pattern!
    public static class PalinaViewHolder extends RecyclerView.ViewHolder {
        //final TextView rowStopIcon;
        final TextView routeIDTextView;
        final CardView routeCard;
        final TextView rowRouteDestination;
        final TextView rowRouteTimetable;
        final ImageView busIcon;

        public PalinaViewHolder(@NonNull View view) {
            super(view);
            routeIDTextView = view.findViewById(R.id.routeNameTextView);
            routeCard = view.findViewById(R.id.routeCard);
            rowRouteDestination = view.findViewById(R.id.routeDestination);
            rowRouteTimetable = view.findViewById(R.id.routesThatStopHere);
            busIcon = view.findViewById(R.id.arrivalsBusIcon);
        }
    }
    private static Capitalize getCapitalize(SharedPreferences shPr, String key){
        String capitalize = shPr.getString(key, "");

        switch (capitalize.trim()){
            case "KEEP":
                return Capitalize.DO_NOTHING;
            case "CAPITALIZE_ALL":
                return Capitalize.ALL;

            case "CAPITALIZE_FIRST":
                return Capitalize.FIRST;
        }
        return  Capitalize.DO_NOTHING;
    }

    private void openPopupMenuDetails(Context con, View view, Route route){
        PopupMenu popup = new PopupMenu(con, view, Gravity.END);
        popup.inflate(R.menu.menu_arrivals_line_item);
        if (route.destinazione == null || route.destinazione.isEmpty()) {
            popup.getMenu().findItem(R.id.action_show_direction).setVisible(false);
        }
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_open_line) {
                mRouteListener.requestShowingRoute(route);
                return true;
            } else if (id == R.id.action_show_direction) {
                mRouteListener.showRouteFullDirection(route);
                return true;
            } else if(id == R.id.action_watch_line_arrivals){
                mRouteListener.watchArrivalTimes(route);
            }
            return false;
        });
        popup.show();
    }

    public PalinaAdapter(Context context, Palina p, PalinaClickListener listener, boolean hideEmptyRoutes) {
        Comparator<Passaggio> sorter = null;
        if (p.getPassaggiSourceIfAny()== Passaggio.Source.GTTJSON){
            sorter = new PassaggiSorter();
        }
        final List<Route> routes;
        if (hideEmptyRoutes){
            // build the routes by filtering them
            routes = new ArrayList<>();
            for(Route r: p.queryAllRoutes()){
                //add only if there is at least one passage
                if (r.numPassaggi()>0){
                    routes.add(r);
                }
            }
        } else
            routes = p.queryAllRoutes();
        for(Route r: routes){
            if (sorter==null) Collections.sort(r.passaggi);
            else Collections.sort(r.passaggi, sorter);
        }

        Collections.sort(routes,new RouteSorterByArrivalTime());

        mRoutes = routes;
        KEY_CAPITALIZE = context.getString(R.string.pref_arrival_times_capit);
        SharedPreferences defSharPref = PreferenceManager.getDefaultSharedPreferences(context);
        defSharPref.registerOnSharedPreferenceChangeListener(this);
        this.capit = getCapitalize(defSharPref, KEY_CAPITALIZE);

        this.mRouteListener = listener;
    }



    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if(key.equals(KEY_CAPITALIZE)){
            capit = getCapitalize(sharedPreferences, KEY_CAPITALIZE);

            notifyDataSetChanged();
        }
    }

    enum Capitalize{
        DO_NOTHING, ALL, FIRST
    }

    public interface PalinaClickListener{
        /**
         * Simple click listener for the whole line (show info)
         * @param route for toast
         */
        void showRouteFullDirection(Route route);

        /**
         * Show the line with all the stops in the line screen
         * @param route partial line info
         */
        void requestShowingRoute(Route route);

        /**
         * Request
         */
        void watchArrivalTimes(@NonNull Route route);
    }
}
