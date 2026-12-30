package it.reyboz.bustorino.services

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

object ArrivalsStopServiceState {

    private val _isRunning = MutableLiveData(false)
    val isRunning: LiveData<Boolean> = _isRunning

    fun setRunning(running: Boolean) = _isRunning.postValue(running)
    private val _stopRunning = MutableLiveData("")
    val stopIDRunning: LiveData<String> = _stopRunning

    fun setStop(stopID: String) = _stopRunning.postValue(stopID)

}