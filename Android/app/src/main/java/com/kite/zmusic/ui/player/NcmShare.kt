package com.kite.zmusic.ui.player

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.kite.zmusic.data.TrackRow
import com.kite.zmusic.i18n.t

internal enum class NcmShareTarget {
    WeChatMoments,
    WeChatFriend,
    QqFriend,
    CopyLink,
    SaveToAlbum,
}

internal object NcmShare {
    private const val PKG_WECHAT = "com.tencent.mm"
    private const val PKG_QQ = "com.tencent.mobileqq"

    fun songPageUrl(songId: Long, qishui: Boolean = false): String? {
        if (songId <= 0L) return null
        if (qishui) return null
        return "https://music.163.com/song?id=$songId"
    }

    fun programPageUrl(programId: Long): String? {
        if (programId <= 0L) return null
        return "https://music.163.com/program?id=$programId"
    }

    fun copyProgramLink(context: Context, programId: Long): Boolean {
        val url = programPageUrl(programId) ?: return false
        return copyUrl(context, url)
    }

    fun copyLink(context: Context, track: TrackRow, qishui: Boolean = false): Boolean {
        if (qishui) {
            val text = listOf(track.name, track.artists).filter { it.isNotBlank() }.joinToString(" - ")
            if (text.isBlank()) return false
            return copyUrl(context, text)
        }
        val url = songPageUrl(track.id) ?: return false
        return copyUrl(context, url)
    }

    fun send(context: Context, track: TrackRow, target: NcmShareTarget, qishui: Boolean = false): NcmShareResult {
        if (target != NcmShareTarget.CopyLink) return NcmShareResult.Failed
        return if (copyLink(context, track, qishui)) {
            NcmShareResult.Copied
        } else {
            NcmShareResult.NoLink
        }
    }

    fun sendImage(
        context: Context,
        imageUri: Uri,
        target: NcmShareTarget,
    ): NcmShareResult {
        if (target == NcmShareTarget.SaveToAlbum) {
            return saveImage(context, imageUri)
        }
        if (target == NcmShareTarget.CopyLink) return NcmShareResult.Failed
        val launched = when (target) {
            NcmShareTarget.WeChatFriend -> launchImage(
                context,
                imageUri,
                PKG_WECHAT,
                "com.tencent.mm.ui.tools.ShareImgUI",
            )
            NcmShareTarget.WeChatMoments -> launchImage(
                context,
                imageUri,
                PKG_WECHAT,
                "com.tencent.mm.ui.tools.ShareToTimeLineUI",
            )
            NcmShareTarget.QqFriend -> launchImage(
                context,
                imageUri,
                PKG_QQ,
                "com.tencent.mobileqq.activity.JumpActivity",
                "com.tencent.mobileqq.activity.qfileJumpActivity",
            )
            NcmShareTarget.CopyLink, NcmShareTarget.SaveToAlbum -> false
        }
        if (launched) return NcmShareResult.Opened
        return when (target) {
            NcmShareTarget.WeChatFriend, NcmShareTarget.WeChatMoments ->
                if (!isInstalled(context, PKG_WECHAT)) {
                    NcmShareResult.MissingApp(t("微信"))
                } else {
                    NcmShareResult.Failed
                }
            NcmShareTarget.QqFriend ->
                if (!isInstalled(context, PKG_QQ)) {
                    NcmShareResult.MissingApp("QQ")
                } else {
                    NcmShareResult.Failed
                }
            NcmShareTarget.CopyLink, NcmShareTarget.SaveToAlbum -> NcmShareResult.Failed
        }
    }

    fun saveImage(context: Context, imageUri: Uri): NcmShareResult {
        val name = "ZMusic_share_${System.currentTimeMillis()}.png"
        return if (PlayerDisplayQr.saveUriToGallery(context, imageUri, name).isSuccess) {
            NcmShareResult.Saved
        } else {
            NcmShareResult.Failed
        }
    }

    fun imageResultNotice(target: NcmShareTarget, result: NcmShareResult): String? = when (result) {
        NcmShareResult.Opened -> null
        NcmShareResult.Saved -> t("已保存到相册")
        is NcmShareResult.MissingApp -> t("未安装%s", result.appName)
        else -> if (target == NcmShareTarget.SaveToAlbum) t("保存失败") else t("分享失败")
    }

    private fun launchImage(
        context: Context,
        imageUri: Uri,
        packageName: String,
        vararg classes: String,
    ): Boolean {
        context.grantUriPermission(
            packageName,
            imageUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        for (cls in classes) {
            val intent = imageIntent(imageUri).apply {
                component = ComponentName(packageName, cls)
            }
            if (start(context, intent)) return true
        }
        val packaged = imageIntent(imageUri).apply {
            setPackage(packageName)
        }
        return start(context, packaged)
    }

    private fun imageIntent(imageUri: Uri): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            clipData = ClipData.newRawUri("share", imageUri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            removeExtra(Intent.EXTRA_TEXT)
            removeExtra(Intent.EXTRA_TITLE)
            removeExtra(Intent.EXTRA_SUBJECT)
        }
    }

    private fun copyUrl(context: Context, url: String): Boolean {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        cm.setPrimaryClip(ClipData.newPlainText(t("网易云链接"), url))
        return true
    }

    private fun start(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun isInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }
}

internal sealed class NcmShareResult {
    data object Opened : NcmShareResult()
    data object Copied : NcmShareResult()
    data object Saved : NcmShareResult()
    data object NoLink : NcmShareResult()
    data object Failed : NcmShareResult()
    data object CopiedFailed : NcmShareResult()
    data object MomentsPaste : NcmShareResult()
    data class MissingApp(val appName: String) : NcmShareResult()
    data class CopiedMissing(val appName: String) : NcmShareResult()
}
