package com.folio.files.engine

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import java.util.concurrent.atomic.AtomicBoolean
import com.folio.files.BuildConfig
import com.folio.files.model.ShizukuStatus
import com.folio.files.shizuku.IShizukuFileService
import com.folio.files.shizuku.ShizukuFileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

/**
 * Optional, zero-overhead Shizuku UserService controller.
 * Remains completely passive when Shizuku is not installed; binds immediately when available.
 */
class ShizukuController(private val context: Context) {

    private val _status = MutableStateFlow(ShizukuStatus.NOT_INSTALLED)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var fileService: IShizukuFileService? = null

    @Volatile
    private var isBound = false

    private val isRegistered = AtomicBoolean(false)

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShizukuFileService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_fs")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStateAndBind()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        fileService = null
        isBound = false
        _status.value = if (isShizukuInstalled()) ShizukuStatus.NOT_RUNNING else ShizukuStatus.NOT_INSTALLED
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bindUserService()
            } else {
                _status.value = ShizukuStatus.PERMISSION_REQUIRED
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service != null && service.pingBinder()) {
                fileService = IShizukuFileService.Stub.asInterface(service)
                isBound = true
                _status.value = ShizukuStatus.READY
            } else {
                _status.value = ShizukuStatus.ERROR
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            fileService = null
            isBound = false
            refreshStateAndBind()
        }
    }

    fun register() {
        if (isRegistered.compareAndSet(false, true)) {
            try {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionListener)
            } catch (_: Throwable) {
                isRegistered.set(false)
            }
        }
        refreshStateAndBind()
    }

    fun unregister() {
        if (isRegistered.compareAndSet(true, false)) {
            try {
                Shizuku.removeBinderReceivedListener(binderReceivedListener)
                Shizuku.removeBinderDeadListener(binderDeadListener)
                Shizuku.removeRequestPermissionResultListener(permissionListener)
                if (isBound) {
                    Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
                    isBound = false
                }
            } catch (_: Throwable) {
                // Ignore cleanup issues
            }
        }
        fileService = null
    }

    fun launchShizukuApp(): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launchIntent) }.isSuccess
    }

    fun isShizukuInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun refreshStateAndBind() {
        if (!isShizukuInstalled()) {
            _status.value = ShizukuStatus.NOT_INSTALLED
            return
        }
        val alive = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
        if (!alive) {
            _status.value = ShizukuStatus.NOT_RUNNING
            return
        }
        val granted = try {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
        if (!granted) {
            _status.value = ShizukuStatus.PERMISSION_REQUIRED
            return
        }
        if (fileService != null && runCatching { fileService?.ping() == true }.getOrDefault(false)) {
            _status.value = ShizukuStatus.READY
            return
        }
        bindUserService()
    }

    fun requestPermission() {
        if (!isShizukuInstalled()) {
            _status.value = ShizukuStatus.NOT_INSTALLED
            return
        }
        val alive = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
        if (!alive) {
            _status.value = ShizukuStatus.NOT_RUNNING
            launchShizukuApp()
            return
        }
        try {
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                bindUserService()
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
            }
        } catch (_: Throwable) {
            _status.value = ShizukuStatus.ERROR
        }
    }

    fun getService(): IShizukuFileService? {
        val current = fileService
        if (current != null && runCatching { current.asBinder().pingBinder() }.getOrDefault(false)) {
            return current
        }
        return null
    }

    private fun bindUserService() {
        _status.value = ShizukuStatus.CONNECTING
        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        } catch (_: Throwable) {
            _status.value = ShizukuStatus.ERROR
        }
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 4201
    }
}
