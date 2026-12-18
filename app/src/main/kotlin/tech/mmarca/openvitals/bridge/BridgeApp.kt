package tech.mmarca.openvitals.bridge

import android.app.Application
import java.io.File
import tech.mmarca.openvitals.bridge.maps.MapLibrary
import tech.mmarca.openvitals.bridge.maps.MapRecords
import tech.mmarca.openvitals.bridge.maps.MirrorClient
import tech.mmarca.openvitals.bridge.maps.UrlConnectionMirrorTransport
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsReader
import tech.mmarca.openvitals.bridge.vertmatch.VertMatchConnection
import tech.mmarca.openvitals.bridge.vertmatch.VertMatchVault
import tech.mmarca.openvitals.bridge.vertmatch.api.VertMatchConfig
import tech.mmarca.openvitals.bridge.vertmatch.api.VertMatchTokenClient

/** Holds what must exist once per process: the reader and each service's connection. */
class BridgeApp : Application() {
    val reader: OpenVitalsReader by lazy { OpenVitalsReader(this) }

    /** The Mapsforge mirror, told who asks: OpenBridge, its version, and where its code is. */
    val mirror: MirrorClient by lazy {
        MirrorClient(UrlConnectionMirrorTransport("OpenBridge/${BuildConfig.VERSION_NAME} (+https://github.com/Hale-MTU/OpenBridge)"))
    }

    /** The maps waiting for OpenVitals. Also the folder the file provider serves (res/xml/map_files.xml). */
    val maps: MapLibrary by lazy { MapLibrary(File(filesDir, "maps")) }

    /** What each OpenVitals build has taken from [maps], so a region it has is not downloaded again. */
    val mapRecords: MapRecords by lazy { MapRecords(getSharedPreferences("map_records", MODE_PRIVATE)) }

    /** Built on first use. Its constructor reads neither the disk nor the Keystore. */
    internal val vertMatch: VertMatchConnection by lazy {
        val clientId = BuildConfig.VERTMATCH_CLIENT_ID
        val config = VertMatchConfig(
            clientId = clientId,
            redirectUri = if (clientId.isBlank()) "" else VertMatchConnection.redirectUriFor(packageName),
            requestRefreshToken = BuildConfig.VERTMATCH_REFRESH_TOKENS,
        )
        VertMatchConnection(config, VertMatchVault(this), VertMatchTokenClient(config), reader)
    }
}
