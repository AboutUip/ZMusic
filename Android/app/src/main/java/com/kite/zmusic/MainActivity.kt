package com.kite.zmusic

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.kite.zmusic.data.LanguageStore
import com.kite.zmusic.data.ServerConfigRepository
import com.kite.zmusic.i18n.I18n
import com.kite.zmusic.navigation.ZMusicNavHost
import com.kite.zmusic.ui.orientation.OrientationLockApplier
import com.kite.zmusic.ui.orientation.SessionRotationLockStore
import com.kite.zmusic.ui.orientation.ZMusicOrientationHost
import com.kite.zmusic.ui.theme.MainPalette
import com.kite.zmusic.ui.theme.StartupTheme
import com.kite.zmusic.ui.theme.ZMusicTheme

class MainActivity : ComponentActivity() {
    private val bncmFilePick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        (application as ZMusicApplication).container.bncmBridge.onFilePicked(uri)
    }

    override fun attachBaseContext(newBase: Context) {
        val language = LanguageStore.peek(newBase)
        I18n.setLanguage(language)
        super.attachBaseContext(I18n.wrapContext(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 1) 先按系统深浅盖住窗口，避免 XML/默认浅色闪一下
        StartupTheme.applySystemCover(this)
        // 2) 再读用户已存外观，覆盖窗口与 MainPalette，然后才进 loading / 业务
        val app = application as ZMusicApplication
        StartupTheme.applyUserAppearance(this, app.themeStore.current())
        // 尽早重套旋转锁：通知冷启动时系统可能已变成竖屏，不能等 Compose 再锁。
        // 方向锁在会话钉之后，锁定竖屏 / 横屏时覆盖会话钉。
        SessionRotationLockStore.applyTo(this)
        OrientationLockApplier.applyTo(this)
        // 尽早应用已持久化的服务器地址，供后续 OkHttp 请求读取
        ServerConfigRepository(applicationContext)
        (application as ZMusicApplication).qishuiServerStore.applyToRuntime()
        enableEdgeToEdge()
        (application as ZMusicApplication).container.bncmBridge.attach(this, bncmFilePick)
        // edge-to-edge 可能改系统栏，按用户外观再刷一次
        StartupTheme.applyUserAppearance(this, app.themeStore.current())
        consumeOpenPlayerIntent(intent)
        setContent {
            ZMusicTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MainPalette.Page,
                ) {
                    ZMusicOrientationHost(modifier = Modifier.fillMaxSize()) {
                        ZMusicNavHost(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        (application as ZMusicApplication).container.bncmBridge.detach()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        SessionRotationLockStore.applyTo(this)
        OrientationLockApplier.applyTo(this)
    }

    override fun onResume() {
        super.onResume()
        SessionRotationLockStore.applyTo(this)
        OrientationLockApplier.applyTo(this)
        (application as ZMusicApplication).appUpdateCoordinator.onHostResumed(this)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 通知 / singleTop 回前台
        SessionRotationLockStore.applyTo(this)
        OrientationLockApplier.applyTo(this)
        consumeOpenPlayerIntent(intent)
    }

    private fun consumeOpenPlayerIntent(intent: android.content.Intent?) {
        if (intent == null) return
        val open = intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false) ||
            intent.action == ACTION_OPEN_PLAYER
        if (!open) return
        (application as ZMusicApplication).playbackBridge.requestOpenPlayer()
        intent.removeExtra(EXTRA_OPEN_PLAYER)
        if (intent.action == ACTION_OPEN_PLAYER) {
            intent.action = android.content.Intent.ACTION_MAIN
        }
    }

    companion object {
        const val ACTION_OPEN_PLAYER = "com.kite.zmusic.OPEN_PLAYER"
        const val EXTRA_OPEN_PLAYER = "open_player"
    }
}
