package it.reyboz.bustorino.fragments

import android.Manifest
import android.app.Dialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.DialogFragment
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.reyboz.bustorino.R
import it.reyboz.bustorino.backend.Palina
import it.reyboz.bustorino.databinding.FragmentDialogLineWatchBinding
import it.reyboz.bustorino.services.ArrivalsStopNotificationService
import it.reyboz.bustorino.services.ArrivalsStopServiceState

class LineAlertDialogFragment : DialogFragment() {

    private var _binding: FragmentDialogLineWatchBinding? = null
    private val binding get() = _binding!!

    private lateinit var lineDisplaySelect: String
    private lateinit var palina: Palina
    private var stopName: String? = null

    // Android 13+: senza il permesso la notifica non verrebbe mostrata
    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startService()
        } else {
            //TODO: Make text in strings
            Toast.makeText(
                requireContext(),
                "Serve il permesso per le notifiche",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val args = requireArguments()
        palina = if (Build.VERSION.SDK_INT >= 33) {
            args.getParcelable(ARG_PALINA, Palina::class.java)!!
        } else {
            @Suppress("DEPRECATION")
            args.getParcelable<Palina>(ARG_PALINA)!!
        }
        lineDisplaySelect = args.getString(ARG_LINE)!!
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        _binding = FragmentDialogLineWatchBinding.inflate(layoutInflater)

        val running = ArrivalsStopServiceState.isRunning.value == true
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
        val initial = prefs.getInt(PREF_ALERT_MINUTES, DEFAULT_MINUTES).coerceIn(0, MAX_MINUTES)

        val stopId = palina.ID
        with(binding) {
            lineTitleTextView.text = getString(R.string.dialog_line_watch_title, lineDisplaySelect)
            stopDialogLineTextView.text = getString(R.string.dialog_line_watch_text_stop, palina.stopIDWithName)

            alertSlider.setLabelFormatter { "${it.toInt()} min" }
            alertSlider.value = initial.toFloat()
            updateLabel(initial)
            alertSlider.addOnChangeListener { _, value, _ -> updateLabel(value.toInt()) }

            confirmButton.text = if (running) getString(R.string.update_simple) else getString(R.string.start_monitoring)
            confirmButton.setOnClickListener { onConfirmClicked() }

            stopButton.visibility = if(running) View.VISIBLE else View.GONE
            stopButton.setOnClickListener {
                ArrivalsStopNotificationService.stopService(requireContext())
                dismiss()
            }
        }

        return MaterialAlertDialogBuilder(requireContext())
            //.setTitle("Linea $lineDisplaySelect")
            .setView(binding.root)
            .create()
    }

    private fun updateLabel(minutes: Int) {
        binding.alertLabel.text =
            if (minutes == 0) getString(R.string.notification_disabled)
            else
                getString(R.string.dialog_line_alert_time, minutes,
                    if(minutes==1) getString(R.string.minute_single) else getString(R.string.minutes_single))
    }

    private fun onConfirmClicked() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    requireContext(), Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED

        if (needsPermission) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startService()
        }
    }

    private fun startService() {
        val minutes = binding.alertSlider.value.toInt()
        PreferenceManager.getDefaultSharedPreferences(requireContext())
            .edit().putInt(PREF_ALERT_MINUTES, minutes).apply()
        val routesF = palina.queryAllRoutes().filter { it.displayCode == lineDisplaySelect }
        if(routesF.isEmpty()) return

        ArrivalsStopNotificationService.startService(requireContext(),
            palina.ID, routesF[0].displayCode, routesF[0].gtfsId, minutes,
            arrayOf(routesF[0].passaggiSource)
        )
        dismiss()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "LineAlertDialog"
        private const val ARG_PALINA = "palina"
        private const val ARG_STOP_NAME = "stopName"
        private const val ARG_SOURCES = "sources"
        private const val ARG_LINE = "line"
        private const val PREF_ALERT_MINUTES = "pref_alert_minutes"
        private const val DEFAULT_MINUTES = 5
        private const val MAX_MINUTES = 30

        fun newInstance(
            palina: Palina,
            routeSelect: String,
        ) = LineAlertDialogFragment().apply {
            arguments = Bundle().apply {
                putParcelable(ARG_PALINA, palina)
                putString(ARG_LINE, routeSelect)
            }
        }
    }
}