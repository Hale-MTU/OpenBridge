package tech.mmarca.openvitals.bridge.maps

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.ui.BridgeScaffold
import tech.mmarca.openvitals.bridge.ui.theme.OpenBridgeTheme

/**
 * The map screen: from the first screen, or from OpenVitals' offline maps settings
 * ([MapHandoff.DownloadAction]), in which case the maps go back to the OpenVitals that asked.
 */
class MapsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The app that started this screen, as Android reports it: only used to pick among OpenVitals builds.
        val caller = referrer?.takeIf { it.scheme == "android-app" }?.host
        setContent {
            OpenBridgeTheme {
                val viewModel: MapsViewModel = viewModel()
                val state by viewModel.state.collectAsStateWithLifecycle()
                val handoff = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    viewModel.onHandoffResult(accepted = result.resultCode == Activity.RESULT_OK)
                }
                // The download's notification. Without it the download still runs, unseen.
                var again by remember { mutableStateOf(false) }
                val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    viewModel.download(again)
                }
                LaunchedEffect(caller) { viewModel.setCaller(caller) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
                // Back is a folder up, and leaves only from the first one.
                val inFolder = state.folder.isNotEmpty()
                BackHandler(enabled = inFolder, onBack = viewModel::up)
                BridgeScaffold(
                    title = if (inFolder) MapsforgeMirror.displayName(state.folder) else stringResource(R.string.home_maps),
                    onBack = { if (inFolder) viewModel.up() else finish() },
                ) {
                    MapsScreen(
                        state = state,
                        actions = MapsActions(
                            onOpen = viewModel::open,
                            onSelect = viewModel::select,
                            onCloseSelected = viewModel::closeSelected,
                            onWithElevation = viewModel::setWithElevation,
                            onDownload = { downloadAgain ->
                                again = downloadAgain
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.download(downloadAgain)
                                }
                            },
                            onCancelDownload = viewModel::cancelDownload,
                            onSend = { set ->
                                viewModel.handoff(set)?.let { intent ->
                                    try {
                                        handoff.launch(intent)
                                    } catch (_: ActivityNotFoundException) {
                                        viewModel.onHandoffFailed()
                                    }
                                }
                            },
                            onDelete = viewModel::delete,
                            onSelectTarget = viewModel::selectTarget,
                            onDismissMessage = viewModel::dismissMessage,
                        ),
                    )
                }
            }
        }
    }
}
