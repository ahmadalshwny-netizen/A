package com.droidtask.manager.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.droidtask.manager.data.NetworkConnectionInfo
import com.droidtask.manager.data.ProcessInfo
import com.droidtask.manager.data.SystemMetrics
import com.droidtask.manager.data.SystemMonitor
import com.droidtask.manager.shizuku.ShizukuManager
import com.droidtask.manager.termux.TermuxBridge
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SortBy { CPU, RAM, NAME }

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val shizuku = ShizukuManager(application)
    private val monitor = SystemMonitor(application, shizuku)

    val shizukuState = shizuku.state

    private val _metrics = MutableStateFlow(SystemMetrics())
    val metrics = _metrics.asStateFlow()

    private val _cpuHistory = MutableStateFlow(List(30) { 0f })
    val cpuHistory = _cpuHistory.asStateFlow()

    private val _ramHistory = MutableStateFlow(List(30) { 0f })
    val ramHistory = _ramHistory.asStateFlow()

    private val _processes = MutableStateFlow<List<ProcessInfo>>(emptyList())
    val processes = _processes.asStateFlow()

    private val _connections = MutableStateFlow<List<NetworkConnectionInfo>>(emptyList())
    val connections = _connections.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _sortBy = MutableStateFlow(SortBy.CPU)
    val sortBy = _sortBy.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage = _toastMessage.asStateFlow()

    init {
        shizuku.init()
        startMetricsLoop()
        startProcessesLoop()
    }

    private fun startMetricsLoop() {
        viewModelScope.launch {
            while (isActive) {
                val m = monitor.readSystemMetrics()
                _metrics.value = m
                _cpuHistory.value = (_cpuHistory.value.drop(1) + m.cpuUsagePercent)
                val ramPct = if (m.totalRamMb > 0) (m.usedRamMb * 100f / m.totalRamMb) else 0f
                _ramHistory.value = (_ramHistory.value.drop(1) + ramPct)
                delay(1000L)
            }
        }
    }

    private fun startProcessesLoop() {
        viewModelScope.launch {
            while (isActive) {
                if (shizuku.state.value.isServiceConnected) {
                    _processes.value = monitor.fetchProcesses()
                    _connections.value = monitor.fetchNetworkConnections()
                }
                delay(2500L)
            }
        }
    }

    fun refreshNow() {
        shizuku.refreshAndBind()
        viewModelScope.launch {
            _processes.value = monitor.fetchProcesses()
            _connections.value = monitor.fetchNetworkConnections()
        }
    }

    fun setSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun setSortBy(sort: SortBy) {
        _sortBy.value = sort
    }

    fun endTask(proc: ProcessInfo) {
        viewModelScope.launch {
            monitor.killProcess(proc.pid)
            _toastMessage.value = "تم إنهاء العملية PID ${proc.pid}"
            _processes.value = monitor.fetchProcesses()
        }
    }

    fun forceStopApp(proc: ProcessInfo) {
        viewModelScope.launch {
            monitor.forceStopApp(proc.name)
            _toastMessage.value = "تم إيقاف التطبيق إجبارياً: ${proc.appLabel ?: proc.name}"
            _processes.value = monitor.fetchProcesses()
        }
    }

    fun runInTermux(command: String, background: Boolean = false) {
        val result = TermuxBridge.runCommand(getApplication(), command, background)
        result.onSuccess {
            _toastMessage.value = "تم إرسال الأمر إلى Termux"
        }.onFailure { err ->
            _toastMessage.value = err.message
        }
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        shizuku.cleanup()
    }
}
