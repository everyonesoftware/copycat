package org.everyonesoftware.copycat

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import net.everyonesoftware.android.updates.UpdatePanelContent
import net.everyonesoftware.android.updates.UpdatePanelStage
import net.everyonesoftware.android.updates.UpdatePanelState

internal object CopycatUpdates {
    private const val RELEASES = "https://github.com/everyonesoftware/copycat/releases/latest"

    @JvmStatic
    fun create(activity: MainActivity, kitten: KittenTheme): View {
        @Suppress("DEPRECATION")
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "Unknown"
        val light = Color(kitten.bg).luminance() > .5f
        val scheme = (if (light) lightColorScheme() else darkColorScheme()).copy(
            primary = Color(kitten.accent), onPrimary = Color(kitten.onAccent),
            background = Color(kitten.bg), onBackground = Color(kitten.text),
            surface = Color(kitten.surface), onSurface = Color(kitten.text),
            onSurfaceVariant = Color(kitten.muted), outline = Color(kitten.border),
        )
        return ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                var error by remember { mutableStateOf<String?>(null) }
                MaterialTheme(colorScheme = scheme) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Updates", color = scheme.onBackground, style = MaterialTheme.typography.headlineMedium)
                        Text("Check now opens GitHub. Sign in with an account that can access Copycat to check for and download updates.",
                            color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        UpdatePanelContent(
                            update = UpdatePanelState(version, if (error == null) UpdatePanelStage.IDLE else UpdatePanelStage.ERROR,
                                hasChecked = false, release = null, error = error, downloadedBytes = 0),
                            onCheck = {
                                error = try {
                                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES)))
                                    null
                                } catch (_: ActivityNotFoundException) {
                                    "No browser is available to open GitHub."
                                } catch (_: SecurityException) {
                                    "Android could not open GitHub."
                                }
                            }, onDownload = {}, onCancelDownload = {},
                        )
                    }
                }
            }
        }
    }
}
