package com.listen.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.theme.ListenTheme
import com.listen.app.ui.EmptyState
import com.listen.app.ui.ListenRoot
import com.listen.app.ui.LocalAppGraph
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as ListenApp).graph
        setContent {
            val stored by graph.settings.settings.collectAsStateWithLifecycle()
            val choice = stored?.theme ?: return@setContent
            val theme = choice.resolve(Build.VERSION.SDK_INT, isSystemInDarkTheme())
            LaunchedEffect(theme.dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { theme.dark }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            CompositionLocalProvider(LocalAppGraph provides graph) {
                ListenTheme(theme) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        LibraryAccessGate { ListenRoot() }
                    }
                }
            }
        }
    }
}

private val audioPermission =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

/**
 * Asks for audio access (and notifications on 13+) once, rescans the moment access is granted,
 * and notices a grant made in system settings when the app resumes.
 */
@Composable
private fun LibraryAccessGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val graph = LocalAppGraph.current
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    var hasAudio by remember { mutableStateOf(granted(audioPermission)) }
    var asked by rememberSaveable { mutableStateOf(false) }

    fun onAccess(now: Boolean) {
        if (now && !hasAudio) graph.appScope.launch { graph.library.rescan() }
        hasAudio = now
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        onAccess(granted(audioPermission))
    }
    val wanted = buildList {
        add(audioPermission)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    LaunchedEffect(Unit) {
        if (!asked && wanted.any { !granted(it) }) launcher.launch(wanted)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onAccess(granted(audioPermission)) }

    if (hasAudio) {
        content()
    } else {
        Box(Modifier.fillMaxSize()) {
            EmptyState(
                icon = Icons.Rounded.LibraryMusic,
                title = stringResource(R.string.access_title),
                body = stringResource(R.string.access_body),
            ) {
                Button(onClick = {
                    val activity = context as? ComponentActivity
                    val blocked = asked && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, audioPermission)
                    if (blocked) {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    } else {
                        launcher.launch(wanted)
                    }
                }) { Text(stringResource(R.string.allow_access)) }
            }
        }
    }
}
