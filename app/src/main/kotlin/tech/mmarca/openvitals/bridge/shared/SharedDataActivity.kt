package tech.mmarca.openvitals.bridge.shared

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.openSharingSettings
import tech.mmarca.openvitals.bridge.ui.BridgeScaffold
import tech.mmarca.openvitals.bridge.ui.theme.OpenBridgeTheme

/** OpenVitals' data groups: which ones OpenBridge may read, and what it gets from each. */
class SharedDataActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenBridgeTheme {
                val viewModel: SharedDataViewModel = viewModel()
                val state by viewModel.state.collectAsStateWithLifecycle()
                // Android's own dialog. After two refusals it no longer shows, and answers no at once.
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
                    viewModel.onAnswer(refused = answers.any { (name, allowed) -> !allowed && !shouldShowRequestPermissionRationale(name) })
                }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
                BackHandler(enabled = state.opened != null, onBack = viewModel::close)
                val opened = state.opened
                BridgeScaffold(
                    title = stringResource(opened?.title ?: R.string.shared_title),
                    onBack = { if (opened != null) viewModel.close() else finish() },
                ) {
                    if (opened != null) {
                        GroupScreen(state.reading)
                    } else {
                        SharedDataScreen(
                            state = state,
                            actions = SharedDataActions(
                                onSelectBuild = viewModel::selectBuild,
                                onAllow = { group -> ask.launch(viewModel.permissionFor(group)) },
                                onOpen = viewModel::open,
                                onOpenSharingSettings = { openSharingSettings(state.build) },
                                onOpenAppSettings = ::openAppSettings,
                                onTryAgain = viewModel::refresh,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun openAppSettings() =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
}
