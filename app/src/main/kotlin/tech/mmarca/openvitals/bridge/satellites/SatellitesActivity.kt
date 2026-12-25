package tech.mmarca.openvitals.bridge.satellites

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.ui.BridgeScaffold
import tech.mmarca.openvitals.bridge.ui.screenContent
import tech.mmarca.openvitals.bridge.ui.theme.OpenBridgeTheme
import tech.mmarca.openvitals.bridge.ui.theme.Spacing

/** Satellite data for OpenWatch's watches: its two switches, and how the last files went. */
class SatellitesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenBridgeTheme {
                BridgeScaffold(title = stringResource(R.string.satellites_title), onBack = ::finish) {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
                        modifier = Modifier.screenContent(),
                    ) {
                        item { SatellitesCard() }
                    }
                }
            }
        }
    }
}
