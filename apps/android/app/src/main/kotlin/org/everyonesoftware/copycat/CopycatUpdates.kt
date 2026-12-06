package org.everyonesoftware.copycat

import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.everyonesoftware.android.updates.UpdatePanelContent
import net.everyonesoftware.android.updates.UpdatePanelStage

internal object CopycatUpdates {
    @JvmStatic
    fun create(activity: MainActivity, kitten: KittenTheme, updater: CopycatUpdateController): View {
        val light = Color(kitten.bg).luminance() > .5f
        val scheme = (if (light) lightColorScheme() else darkColorScheme()).copy(
            primary = Color(kitten.accent), onPrimary = Color(kitten.onAccent),
            primaryContainer = Color(kitten.bg), onPrimaryContainer = Color(kitten.text),
            background = Color(kitten.bg), onBackground = Color(kitten.text),
            surface = Color(kitten.surface), onSurface = Color(kitten.text),
            onSurfaceVariant = Color(kitten.muted), outline = Color(kitten.border),
        )
        return ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val bytes by updater.downloadedBytes.collectAsState()
                MaterialTheme(colorScheme = scheme) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.surface,
                        contentColor = scheme.onSurface,
                        border = BorderStroke(1.dp, scheme.outline),
                    ) {
                        Column(Modifier.padding(start = 15.dp, end = 15.dp, top = 13.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (updater.cancelling) {
                                Text("Cancelling download…", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    color = scheme.onSurfaceVariant)
                            }
                            UpdatePanelContent(
                                update = updater.panel.copy(downloadedBytes = bytes),
                                onCheck = updater::check,
                                onDownload = updater::download,
                                onCancelDownload = updater::cancelDownload,
                                header = {
                                    val stage = updater.panel.stage
                                    val checking = stage == UpdatePanelStage.CHECKING
                                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(Modifier.padding(end = 12.dp)) {
                                            Text("Current Version", Modifier.semantics { heading() }, color = scheme.onSurface,
                                                style = MaterialTheme.typography.titleSmall)
                                            Text(updater.panel.installedVersion, color = scheme.onSurface,
                                                style = MaterialTheme.typography.headlineMedium)
                                        }
                                        Button(updater::check, Modifier.heightIn(min = 48.dp).testTag("updates-check"),
                                            enabled = !checking && !updater.waitingForAndroid &&
                                                stage != UpdatePanelStage.DOWNLOADING && stage != UpdatePanelStage.VERIFYING,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
                                        ) { Text(if (checking) "Checking…" else "Check for updates") }
                                    }
                                },
                                readyContent = {
                                    updater.installHint?.let {
                                        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                            color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Button(
                                        onClick = activity::installUpdate,
                                        enabled = !updater.waitingForAndroid,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("updates-install"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
                                    ) { Text("Install update") }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
