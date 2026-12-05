package com.kite.zmusic.data

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 设备网络：在线 / 波动（1 分钟宽限）/ 离线。
 * 链路真正消失仍先宽限；启动探测已经确认没有公网时直接离线，不再误进 IP 页。
 * 宽限结束仍不通 → 回主页并进入离线页；恢复后逐步刷新仓库。
 * 灵动岛文案由主界面订阅相位后再发，避免启动页期间被消费掉。
 */
class NetworkModeController(
    app: Application,
    private val homeFeed: HomeFeedRepository,
    private val libraryHome: LibraryHomeRepository,
    private val liked: LikedPlaylistRepository,
) {
    private val appContext = app.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val initialOnline = appContext.hasNetworkLink()
    private val _state = MutableStateFlow(
        NetworkUiState(
            phase = if (initialOnline) NetworkPhase.Online else NetworkPhase.Offline,
            online = initialOnline,
        ),
    )
    val state: StateFlow<NetworkUiState> = _state.asStateFlow()

    private val _commands = MutableSharedFlow<NetworkCommand>(extraBufferCapacity = 1)
    val commands: SharedFlow<NetworkCommand> = _commands.asSharedFlow()

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var graceJob: Job? = null
    private var restoreJob: Job? = null
    private var watchdogJob: Job? = null
    private var confirmJob: Job? = null
    private var proveJob: Job? = null
    private var probing = false
    private var allowUnvalidatedOnline = false
    private var started = false

    fun start() {
        if (started) return
        started = true
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                appContext.mainExecutor.execute {
                    onLinkPosted()
                    if (NetworkSignals.forceOffline.get()) restartConfirm(800)
                }
            }

            override fun onLost(network: Network) = postLink()
            override fun onUnavailable() = postLink()
            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) = postLink()
        }
        callback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        applyLink(appContext.hasNetworkLink())
        startWatchdog()
    }

    /** 网卡还在，但音乐地址和公网都没有应答。固定离线，直到公网或音乐地址恢复。 */
    fun holdOfflineNoInternet() {
        NetworkSignals.forceOffline.set(true)
        proveJob?.cancel()
        graceJob?.cancel()
        graceJob = null
        val prev = _state.value
        if (prev.phase != NetworkPhase.Offline || prev.online) {
            commit(prev.phase, NetworkPhase.Offline, false)
        }
        restartConfirm(15_000)
    }

    /**
     * 启动探测已经连上音乐服务。取消还在进行的公网复核，避免它晚一步把人拉回离线。
     */
    fun noteMusicServerReachable() {
        proveJob?.cancel()
        NetworkSignals.forceOffline.set(false)
        confirmJob?.cancel()
        confirmJob = null
        if (!appContext.hasNetworkLink()) return
        allowUnvalidatedOnline = true
        applyLink(true)
    }

    /** 链路已经没了，跳过波动宽限，直接进离线。 */
    fun snapOffline() {
        NetworkSignals.forceOffline.set(false)
        confirmJob?.cancel()
        confirmJob = null
        proveJob?.cancel()
        graceJob?.cancel()
        graceJob = null
        val prev = _state.value
        if (prev.phase != NetworkPhase.Offline || prev.online) {
            commit(prev.phase, NetworkPhase.Offline, false)
        }
    }

    private fun postLink() {
        appContext.mainExecutor.execute { onLinkPosted() }
    }

    private fun onLinkPosted() {
        if (NetworkSignals.forceOffline.get() && appContext.hasValidatedInternet()) {
            NetworkSignals.forceOffline.set(false)
            confirmJob?.cancel()
            confirmJob = null
        }
        applyLink(appContext.hasNetworkLink())
    }

    private fun applyLink(linkUp: Boolean) {
        if (NetworkSignals.forceOffline.get()) {
            allowUnvalidatedOnline = false
            val prev = _state.value
            if (prev.phase != NetworkPhase.Offline || prev.online) {
                commit(prev.phase, NetworkPhase.Offline, false)
            }
            return
        }
        val prev = _state.value
        if (linkUp &&
            prev.phase != NetworkPhase.Online &&
            !allowUnvalidatedOnline &&
            !appContext.hasValidatedInternet()
        ) {
            proveBeforeOnline()
            return
        }
        allowUnvalidatedOnline = false
        val next = NetworkPhaseLogic.onLinkChanged(prev.phase, linkUp)
        if (next == prev.phase && linkUp == prev.online) return
        commit(prev.phase, next, linkUp)
    }

    private fun proveBeforeOnline() {
        if (proveJob?.isActive == true) return
        proveJob = scope.launch {
            val ok = usableAgain()
            if (!isActive || NetworkSignals.forceOffline.get()) return@launch
            if (!appContext.hasNetworkLink()) {
                applyLink(false)
                return@launch
            }
            if (ok) {
                allowUnvalidatedOnline = true
                applyLink(true)
            } else {
                holdOfflineNoInternet()
            }
        }
    }

    private fun restartConfirm(delayMs: Long) {
        if (probing) return
        confirmJob?.cancel()
        confirmJob = scope.launch {
            var wait = delayMs
            while (isActive && NetworkSignals.forceOffline.get()) {
                delay(wait)
                if (!NetworkSignals.forceOffline.get()) return@launch
                if (!appContext.hasNetworkLink()) {
                    wait = 5_000
                    continue
                }
                probing = true
                val ok = try {
                    usableAgain()
                } catch (e: CancellationException) {
                    probing = false
                    throw e
                } finally {
                    probing = false
                }
                if (!NetworkSignals.forceOffline.get()) return@launch
                if (ok && appContext.hasNetworkLink()) {
                    NetworkSignals.forceOffline.set(false)
                    allowUnvalidatedOnline = true
                    applyLink(true)
                    return@launch
                }
                wait = 15_000
            }
        }
    }

    private suspend fun usableAgain(): Boolean {
        if (appContext.hasValidatedInternet()) return true
        if (!appContext.hasNetworkLink()) return false
        if (PublicInternetProbe.reachable()) return true
        if (!appContext.hasNetworkLink()) return false
        return NcmConnectivityClient.forStartup().probe().hostAnswered
    }

    private fun commit(from: NetworkPhase, to: NetworkPhase, online: Boolean) {
        _state.value = NetworkUiState(phase = to, online = online)
        when {
            from == NetworkPhase.Online && to == NetworkPhase.Fluctuating -> {
                startGraceWatch()
            }
            from != NetworkPhase.Offline && to == NetworkPhase.Offline -> {
                graceJob?.cancel()
                graceJob = null
                _commands.tryEmit(NetworkCommand.ForceHome)
            }
            to == NetworkPhase.Online && from != NetworkPhase.Online -> {
                graceJob?.cancel()
                graceJob = null
                restoreServices()
            }
        }
        if (to == NetworkPhase.Online) {
            watchdogJob?.cancel()
            watchdogJob = null
        } else {
            startWatchdog()
        }
    }

    private fun startWatchdog() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = scope.launch {
            while (isActive && _state.value.phase != NetworkPhase.Online) {
                delay(2_000)
                applyLink(appContext.hasNetworkLink())
            }
        }
    }

    private fun startGraceWatch() {
        graceJob?.cancel()
        graceJob = scope.launch {
            val deadline = SystemClock.elapsedRealtime() + NetworkPhaseLogic.GRACE_MS
            while (isActive) {
                val linkUp = appContext.hasNetworkLink()
                if (linkUp) {
                    applyLink(true)
                    return@launch
                }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    val prev = _state.value.phase
                    val next = NetworkPhaseLogic.onGraceExpired(prev, false)
                    if (next != prev) commit(prev, next, false)
                    return@launch
                }
                delay(1_000)
            }
        }
    }

    private fun restoreServices() {
        restoreJob?.cancel()
        restoreJob = scope.launch {
            delay(280)
            runCatching { homeFeed.refresh(force = true) }
            delay(420)
            runCatching { libraryHome.refresh(force = true) }
            delay(420)
            runCatching { liked.prefetchOnAppReady() }
        }
    }
}
