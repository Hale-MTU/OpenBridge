package tech.mmarca.openvitals.bridge.maps

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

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
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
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
                    Box(modifier = Modifier.safeDrawingPadding()) {
                        MapsScreen(
                            state = state,
                            actions = MapsActions(
                                onBack = ::finish,
                                onOpen = viewModel::open,
                                onUp = viewModel::up,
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
}
