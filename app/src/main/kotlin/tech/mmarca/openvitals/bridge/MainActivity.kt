package tech.mmarca.openvitals.bridge

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import tech.mmarca.openvitals.bridge.maps.MapsActivity
import tech.mmarca.openvitals.bridge.openvitals.openSharingSettings
import tech.mmarca.openvitals.bridge.satellites.PredictedData
import tech.mmarca.openvitals.bridge.satellites.SatelliteData
import tech.mmarca.openvitals.bridge.satellites.SatellitesActivity
import tech.mmarca.openvitals.bridge.shared.SharedDataActivity
import tech.mmarca.openvitals.bridge.ui.BridgeScaffold
import tech.mmarca.openvitals.bridge.ui.HomeActions
import tech.mmarca.openvitals.bridge.ui.HomeScreen
import tech.mmarca.openvitals.bridge.ui.HomeViewModel
import tech.mmarca.openvitals.bridge.ui.SatellitesSummary
import tech.mmarca.openvitals.bridge.ui.theme.OpenBridgeTheme
import tech.mmarca.openvitals.bridge.vertmatch.VertMatchActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenBridgeTheme {
                val viewModel: HomeViewModel = viewModel()
                val state by viewModel.state.collectAsStateWithLifecycle()
                val satellites by remember { SatelliteData.get(this) }.status.collectAsStateWithLifecycle()
                val predicted by remember { PredictedData.get(this) }.status.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
                BridgeScaffold(title = stringResource(R.string.app_name), onBack = null) {
                    HomeScreen(
                        state = state,
                        satellites = SatellitesSummary.of(satellites, predicted),
                        actions = HomeActions(
                            onGetOpenVitals = { openPage(OPENVITALS_PAGE) },
                            onOpenSharingSettings = { openSharingSettings(viewModel.build) },
                            onTryAgain = viewModel::refresh,
                            onOpenMaps = { open(MapsActivity::class.java) },
                            onOpenSharedData = { open(SharedDataActivity::class.java) },
                            onOpenSatellites = { open(SatellitesActivity::class.java) },
                            onOpenVertMatch = if (BuildConfig.VERTMATCH_ENABLED) {
                                { open(VertMatchActivity::class.java) }
                            } else {
                                null
                            },
                            onOpenPrivacyPolicy = { openPage(PRIVACY_POLICY) },
                        ),
                    )
                }
            }
        }
    }

    private fun open(screen: Class<out Activity>) = startActivity(Intent(this, screen))

    /** Opens [page] in the browser, or shows its address on a phone without one. */
    private fun openPage(page: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, page, Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        /** Hale's page, which lists every place OpenVitals can be installed from. */
        const val OPENVITALS_PAGE = "https://hale.ngo/en/openvitals/"

        /** The same page the store listings name. */
        const val PRIVACY_POLICY = "https://hale.ngo/docs/openbridge/privacy/"
    }
}
