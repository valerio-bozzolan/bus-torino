package it.reyboz.bustorino.util

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AlertDialog
import androidx.core.app.ActivityCompat
import androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale
import androidx.core.content.ContextCompat
import it.reyboz.bustorino.R
import it.reyboz.bustorino.fragments.FragmentKind
import java.util.concurrent.atomic.AtomicInteger

class PermissionsHelper private constructor(var maxTimeAsk: Int) {

    private var askedTimesLocation = AtomicInteger(0)

    /**
     * Check if we launch the permission request or not
     */
    fun launchRequestPermissionOrShowMessage(activity: Activity,
                                             launcher: ActivityResultLauncher<Array<String>>,
                                             kindFragment: FragmentKind): Boolean {

         //activity.getSharedPreferences(, Context.MODE_PRIVATE)
        var launched = false
        if(shouldShowRequestPermissionRationale(activity,Manifest.permission.ACCESS_FINE_LOCATION)){
            val strId = when(kindFragment){
                FragmentKind.MAP -> R.string.enable_position_message_map
                else -> R.string.no_permission_dialog_text_location
            }
            Toast.makeText(activity, strId, Toast.LENGTH_LONG).show()
        } else{
            //cannot show the dialog anymore, go to the settings
            openShowAppSettingsLocationDialog(activity)
        }

        val reqTimes = askedTimesLocation.getAndIncrement()
        Log.d(DEBUG_TAG, "Requesting location permissions, asked ${reqTimes} times ")
        if(reqTimes > maxTimeAsk){
            openShowAppSettingsLocationDialog(activity)
        } else{
            launcher.launch(LOCATION_PERMISSIONS)
            launched = true
        }
        return launched
    }


    fun assertLocationPermissions(con: Context, activity: Activity) {
        if (!isPermissionGranted(con, Manifest.permission.ACCESS_FINE_LOCATION) ||
            !isPermissionGranted(con, Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf<String>(Manifest.permission.ACCESS_FINE_LOCATION),
                PERMISSION_REQUEST_POSITION
            )
        }
    }


    companion object{
        const val DEBUG_TAG: String = "BusTO -Permissions"

        const val PERMISSION_REQUEST_POSITION: Int = 33
        const val LOCATION_PERMISSION_GIVEN: String = "loc_permission"
        const val STORAGE_PERMISSION_REQ: Int = 291

        const val PERMISSION_OK: Int = 0
        const val PERMISSION_ASKING: Int = 11
        const val PERMISSION_NEG_CANNOT_ASK: Int = -3

        @JvmField
        val LOCATION_PERMISSIONS: Array<String> = arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )

        @JvmStatic
        fun isPermissionGranted(con: Context, permission: String): Boolean {
            return ContextCompat.checkSelfPermission(con, permission) == PackageManager.PERMISSION_GRANTED
        }
        @JvmStatic
        fun bothLocationPermissionsGranted(con: Context): Boolean {
            return isPermissionGranted(con, Manifest.permission.ACCESS_FINE_LOCATION) &&
                    isPermissionGranted(con, Manifest.permission.ACCESS_COARSE_LOCATION)
        }

        @JvmStatic
        fun anyLocationPermissionsGranted(con: Context): Boolean {
            return isPermissionGranted(con, Manifest.permission.ACCESS_FINE_LOCATION) ||
                    isPermissionGranted(con, Manifest.permission.ACCESS_COARSE_LOCATION)
        }

        /**
         * Check if the system requires the POST_NOTIFICATION permission to send notifications
         * @return true if required
         */
        @JvmStatic
        fun isNotificationPermissionNeeded() = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)



        @Volatile
        private var instance: PermissionsHelper? = null

        fun getInstance(maxTimeAsk: Int) =
            instance ?: synchronized(this) {
                (instance ?: PermissionsHelper(maxTimeAsk).also { instance = it }
                        ).also { it.maxTimeAsk = maxTimeAsk }
            }


        /**
         * Show alert dialog to enable location permission
         */
        @JvmStatic
        fun openShowAppSettingsLocationDialog(con: Context) {
            val builder = AlertDialog.Builder(con)

            builder.setTitle(R.string.no_permission_dialog_title)
            builder.setMessage(R.string.no_permission_dialog_text_location)
            builder.setPositiveButton(
                R.string.no_permission_dialog_open,
                DialogInterface.OnClickListener { dialogInterface: DialogInterface?, i: Int ->
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    intent.setData(Uri.fromParts("package", con.getPackageName(), null))
                    con.startActivity(intent)
                })
            builder.setNegativeButton(android.R.string.cancel, null)
            builder.show()
        }
    }
}
