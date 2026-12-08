package com.kite.zmusic.playback

/**
 * Folia 每 100ms 才取一次频谱。这里留下这段时间里能量最高的那一帧，五段仍是同一时刻的混合。
 * 竖屏和其他界面仍读 [PlaylistCoordinator] 的 StateFlow，不经过这里。
 */
internal object FoliaSpectrumHold {
    private val lock = Any()
    private var peak = AudioSpectrumBands.ZERO

    fun note(bands: AudioSpectrumBands) {
        synchronized(lock) {
            if (energy(bands) >= energy(peak)) peak = bands
        }
    }

    fun consume(): AudioSpectrumBands = synchronized(lock) {
        val out = peak
        peak = AudioSpectrumBands.ZERO
        out
    }

    private fun energy(bands: AudioSpectrumBands): Float =
        bands.foliaBass + bands.foliaLowMid + bands.foliaMid + bands.foliaVocal + bands.foliaTreble
}
