package tech.mmarca.openvitals.bridge.satellites

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.ui.BridgeScaffold
import tech.mmarca.openvitals.bridge.ui.theme.OpenBridgeTheme

/** Satellite data for OpenWatch's watches: its two switches, and how the last files went. */
class SatellitesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenBridgeTheme {
                val data = remember { SatelliteData.get(this) }
                val predictedData = remember { PredictedData.get(this) }
                val status by data.status.collectAsStateWithLifecycle()
                val predicted by predictedData.status.collectAsStateWithLifecycle()
                BridgeScaffold(title = stringResource(R.string.satellites_screen), onBack = ::finish) {
                    SatellitesScreen(
                        status = status,
                        predicted = predicted,
                        onEnabled = { on ->
                            data.setEnabled(on)
                            if (!on) predictedData.setEnabled(false)
                        },
                        onPredictedEnabled = predictedData::setEnabled,
                    )
                }
            }
        }
    }
}
