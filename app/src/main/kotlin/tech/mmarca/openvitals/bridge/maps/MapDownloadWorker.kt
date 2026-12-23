package tech.mmarca.openvitals.bridge.maps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.IOException
import tech.mmarca.openvitals.bridge.BridgeApp
import tech.mmarca.openvitals.bridge.R

/**
 * Downloads one region: its map, then its elevation tiles, into the [MapLibrary]. A foreground
 * job with a notification, started only by a tap. A dropped connection is retried a few times
 * and each retry resumes the file it stopped in. Nothing about the region is logged.
 */
class MapDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(MapDownloadProgress(stem = stem()))

    override suspend fun doWork(): Result {
        val path = inputData.getString(KeyPath) ?: return Result.failure(failure(MapsError.Kind.NOTHING))
        val tiles = inputData.getStringArray(KeyTiles).orEmpty().toList()
        val stem = stem()
        val app = applicationContext as BridgeApp
        val library = app.maps
        val client = app.mirror
        setForeground(foregroundInfo(MapDownloadProgress(stem = stem)))
        return try {
            val map = library.mapFile(stem)
            if (!map.isFile) {
                val expected = inputData.getLong(KeyBytes, 0L)
                val have = java.io.File(map.path + ".part").length()
                if (expected > 0 && library.usableBytes() < expected - have + SpareBytes) {
                    return Result.failure(failure(MapsError.Kind.SPACE, Formatter.formatShortFileSize(applicationContext, expected)))
                }
                var last = MapDownloadProgress(stem = stem)
                val result = client.download(MapsforgeMirror.mapsUrl(path), map, isStopped = { isStopped }) { bytes, total ->
                    last = MapDownloadProgress(stem = stem, bytes = bytes, total = total)
                    report(last)
                }
                when (result) {
                    DownloadResult.NotFound -> return Result.failure(failure(MapsError.Kind.GONE))
                    DownloadResult.Stopped -> return Result.failure(failure(MapsError.Kind.STOPPED))
                    is DownloadResult.Done -> Unit
                }
            }
            var missing = 0
            tiles.forEachIndexed { index, tile ->
                if (isStopped) return Result.failure(failure(MapsError.Kind.STOPPED))
                report(MapDownloadProgress(stem = stem, tileIndex = index + 1, tileCount = tiles.size))
                val file = library.tileFile(stem, tile)
                if (file.isFile) return@forEachIndexed
                when (client.download(MapsforgeMirror.elevationUrl(tile), file, isStopped = { isStopped })) {
                    DownloadResult.NotFound -> missing++
                    DownloadResult.Stopped -> return Result.failure(failure(MapsError.Kind.STOPPED))
                    is DownloadResult.Done -> Unit
                }
            }
            Result.success(workDataOf(KeyStem to stem, KeyMissingTiles to missing))
        } catch (error: IOException) {
            if (runAttemptCount < MaxRetries) {
                Result.retry()
            } else {
                Result.failure(failure(MapsError.Kind.DOWNLOAD, error.message))
            }
        }
    }

    private fun stem(): String = inputData.getString(KeyPath).orEmpty().substringAfterLast('/').removeSuffix(".map")

    private var lastNotification = 0L

    private fun report(progress: MapDownloadProgress) {
        setProgressAsync(progress.toData())
        val now = System.currentTimeMillis()
        if (now - lastNotification >= NotificationEveryMillis) {
            lastNotification = now
            setForegroundAsync(foregroundInfo(progress))
        }
    }

    private fun failure(kind: MapsError.Kind, detail: String? = null): Data =
        workDataOf(KeyStem to stem(), KeyError to kind.name, KeyErrorDetail to detail)

    private fun foregroundInfo(progress: MapDownloadProgress): ForegroundInfo {
        val notification = notification(progress)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NotificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NotificationId, notification)
        }
    }

    private fun notification(progress: MapDownloadProgress): Notification {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        val channelName = applicationContext.getString(R.string.maps_channel)
        manager.createNotificationChannel(NotificationChannel(ChannelId, channelName, NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MapsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(applicationContext, ChannelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.maps_downloading, MapsforgeMirror.displayName(progress.stem)))
            .setContentText(progress.describe(applicationContext))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progress.percent ?: 0, progress.percent == null)
            .addAction(
                0,
                applicationContext.getString(R.string.action_cancel),
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
            )
            .build()
    }

    companion object {
        const val UniqueWorkName = "map-download"

        /** Tags the request with its region, which WorkInfo shows before any progress does. */
        const val StemTag = "stem:"
        const val KeyPath = "path"
        const val KeyTiles = "tiles"
        const val KeyBytes = "bytes"
        const val KeyStem = "stem"

        /** Why a download failed: the name of a [MapsError.Kind], put in words when it is shown. */
        const val KeyError = "error"
        const val KeyErrorDetail = "errorDetail"
        const val KeyMissingTiles = "missingTiles"
        private const val ChannelId = "map_downloads"
        private const val NotificationId = 4101
        private const val NotificationEveryMillis = 1_000L
        private const val MaxRetries = 4

        /** Room left on the disk past the map, so the phone does not fill up. */
        private const val SpareBytes = 200L * 1024 * 1024

        /** Starts a region's download, unless one is running: one at a time. */
        fun enqueue(context: Context, map: MirrorEntry.Map, sizeBytes: Long?, tiles: List<String>) {
            val request = OneTimeWorkRequestBuilder<MapDownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(
                    workDataOf(
                        KeyPath to map.path,
                        KeyTiles to tiles.toTypedArray(),
                        KeyBytes to (sizeBytes ?: 0L),
                    ),
                )
                .addTag(StemTag + map.stem)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UniqueWorkName, ExistingWorkPolicy.KEEP, request)
        }
    }
}

/** Where a download is: the map's bytes, then elevation tile [tileIndex] of [tileCount]. */
data class MapDownloadProgress(
    val stem: String,
    val bytes: Long = 0,
    val total: Long? = null,
    val tileIndex: Int = 0,
    val tileCount: Int = 0,
) {
    val percent: Int?
        get() = when {
            tileCount > 0 -> tileIndex * 100 / tileCount
            total != null && total > 0 -> (bytes * 100 / total).toInt()
            else -> null
        }

    fun describe(context: Context): String {
        fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
        return when {
            tileCount > 0 -> context.getString(R.string.maps_progress_tiles, tileIndex, tileCount)
            total != null -> context.getString(R.string.maps_progress_map, size(bytes), size(total))
            bytes > 0 -> context.getString(R.string.maps_map_size, size(bytes))
            else -> context.getString(R.string.maps_progress_starting)
        }
    }

    fun toData(): Data = workDataOf(
        MapDownloadWorker.KeyStem to stem,
        "bytes" to bytes,
        "total" to (total ?: -1L),
        "tileIndex" to tileIndex,
        "tileCount" to tileCount,
    )

    companion object {
        fun from(data: Data, stem: String): MapDownloadProgress = MapDownloadProgress(
            stem = data.getString(MapDownloadWorker.KeyStem) ?: stem,
            bytes = data.getLong("bytes", 0),
            total = data.getLong("total", -1).takeIf { it >= 0 },
            tileIndex = data.getInt("tileIndex", 0),
            tileCount = data.getInt("tileCount", 0),
        )
    }
}
