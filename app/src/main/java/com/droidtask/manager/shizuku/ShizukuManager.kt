package com.droidtask.manager.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.droidtask.manager.IShellService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class ShizukuState(
    val isBinderAlive: Boolean = false,
    val hasPermission: Boolean = false,
    val isServiceConnected: Boolean = false,
    val uid: Int = -1
)

class ShizukuManager(private val context: Context) {

    private val _state = MutableStateFlow(ShizukuState())
    val state = _state.asStateFlow()

    private var shellService: IShellService? = null
    private val reqCode = 1001

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShellService::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("shizuku_shell")
        .version(1)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shellService = IShellService.Stub.asInterface(service)
            _state.value = _state.value.copy(
                isServiceConnected = shellService != null,
                uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
            )
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            _state.value = _state.value.copy(isServiceConnected = false)
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshAndBind()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shellService = null
        _state.value = ShizukuState()
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == reqCode && grantResult == PackageManager.PERMISSION_GRANTED) {
                refreshAndBind()
            } else {
                refreshStatusOnly()
            }
        }

    fun init() {
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        refreshAndBind()
    }

    fun cleanup() {
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        runCatching { Shizuku.unbindUserService(userServiceArgs, serviceConnection, true) }
    }

    fun requestPermission() {
        if (!Shizuku.pingBinder()) return
        if (Shizuku.isPreV11()) return
        Shizuku.requestPermission(reqCode)
    }

    fun refreshAndBind() {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        _state.value = _state.value.copy(
            isBinderAlive = alive,
            hasPermission = granted,
            uid = if (alive) runCatching { Shizuku.getUid() }.getOrDefault(-1) else -1
        )

        if (alive && granted && shellService == null) {
            runCatching { Shizuku.bindUserService(userServiceArgs, serviceConnection) }
        }
    }

    private fun refreshStatusOnly() {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        _state.value = _state.value.copy(isBinderAlive = alive, hasPermission = granted)
    }

    suspend fun exec(command: String): String = withContext(Dispatchers.IO) {
        val svc = shellService ?: return@withContext ""
        runCatching { svc.execCommand(command) }.getOrElse { "ERROR: ${it.message}" }
    }
}
