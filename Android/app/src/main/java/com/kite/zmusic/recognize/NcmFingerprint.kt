package com.kite.zmusic.recognize

internal data class NcmFp(
    val audioFp: String,
    val duration: Int,
)

internal object NcmFingerprint {
    fun fromPcm16(pcm: ByteArray, sampleRate: Int, seconds: Double): NcmFp {
        val fp = com.kite.zmusic.ncmfp.ncmfp.Ncmfp.fromPCM16(pcm, sampleRate.toLong(), seconds)
        return NcmFp(fp.audioFP, fp.duration.toInt())
    }
}
