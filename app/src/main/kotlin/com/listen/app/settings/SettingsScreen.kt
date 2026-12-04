package com.listen.app.settings

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.BuildConfig
import com.listen.app.R
import com.listen.app.theme.ThemeCatalog
import com.listen.app.theme.tabular
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.LocalContentBottom
import com.listen.app.ui.ScreenHeader
import com.listen.app.ui.formatTotal
import com.listen.app.ui.rescanMessage
import com.listen.app.ui.songCount
import com.listen.domain.Brightness
import com.listen.domain.ThemeChoice
import kotlinx.coroutines.launch

@Composable
private fun Brightness.label() = stringResource(
    when (this) {
        Brightness.System -> R.string.brightness_auto
        Brightness.Light -> R.string.brightness_light
        Brightness.Dark -> R.string.brightness_dark
        Brightness.Obsidian -> R.string.brightness_amoled
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onOpenBlacklist: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stored by graph.settings.theme.collectAsStateWithLifecycle()
    val choice = stored ?: ThemeChoice()
    val snapshot by graph.library.snapshot.collectAsStateWithLifecycle()
    var scanning by remember { mutableStateOf(false) }
    val resolved = choice.resolve(Build.VERSION.SDK_INT, isSystemInDarkTheme())
    val stats = remember(snapshot) {
        Triple(snapshot.visible.sumOf { it.durationMs }, snapshot.artists.size, snapshot.visible.mapTo(HashSet()) { it.path.folder }.size)
    }

    fun choose(next: ThemeChoice) {
        if (next == choice) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        actions.launch {
            settings.setTheme(next)
            null
        }
    }

    val currentLanguage = AppCompatDelegate.getApplicationLocales().get(0)?.language
    fun chooseLanguage(tag: String?) {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        AppCompatDelegate.setApplicationLocales(
            if (tag == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
        )
    }

    LazyColumn(contentPadding = PaddingValues(bottom = LocalContentBottom.current)) {
        item(key = "header") { ScreenHeader(stringResource(R.string.settings)) }
        item(key = "languageTitle") { SectionTitle(stringResource(R.string.language_title)) }
        item(key = "language") {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = currentLanguage == null,
                        onClick = { chooseLanguage(null) },
                        label = { Text(stringResource(R.string.language_system)) },
                    )
                }
                item {
                    FilterChip(
                        selected = currentLanguage == "en",
                        onClick = { chooseLanguage("en") },
                        label = { Text(stringResource(R.string.language_english)) },
                    )
                }
                item {
                    FilterChip(
                        selected = currentLanguage == "zh",
                        onClick = { chooseLanguage("zh-CN") },
                        label = { Text(stringResource(R.string.language_chinese)) },
                    )
                }
                item {
                    FilterChip(
                        selected = currentLanguage == "ja",
                        onClick = { chooseLanguage("ja") },
                        label = { Text(stringResource(R.string.language_japanese)) },
                    )
                }
            }
        }
        item(key = "themeTitle") { SectionTitle(stringResource(R.string.theme_studio)) }
        item(key = "schemes") {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(ThemeChoice.available(Build.VERSION.SDK_INT)) { id ->
                    val preview = remember(id, resolved.dark, resolved.trueBlack) { ThemeCatalog.colorScheme(resolved.copy(scheme = id), context) }
                    SchemeSwatch(ThemeCatalog.label(id), preview, selected = resolved.scheme == id) { choose(choice.copy(scheme = id)) }
                }
            }
        }
        item(key = "brightness") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Brightness.entries.forEachIndexed { index, brightness ->
                    SegmentedButton(
                        selected = choice.brightness == brightness,
                        onClick = { choose(choice.copy(brightness = brightness)) },
                        shape = SegmentedButtonDefaults.itemShape(index, Brightness.entries.size),
                        label = { Text(brightness.label(), maxLines = 1) },
                    )
                }
            }
        }
        item(key = "libraryTitle") { SectionTitle(stringResource(R.string.library)) }
        item(key = "stats") {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Stat(snapshot.visible.size.toString(), stringResource(R.string.songs))
                    Stat(stats.second.toString(), stringResource(R.string.artists))
                    Stat(stats.third.toString(), stringResource(R.string.folders))
                    Stat(formatTotal(context, stats.first), stringResource(R.string.playtime))
                }
            }
        }
        item(key = "rescan") {
            ListItem(
                headlineContent = { Text(stringResource(R.string.rescan_library)) },
                supportingContent = { Text(stringResource(R.string.rescan_library_body)) },
                leadingContent = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                trailingContent = { if (scanning) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = !scanning) {
                    scope.launch {
                        scanning = true
                        actions.attempt { library.rescan() }?.let { actions.notify(rescanMessage(context, it)) }
                        scanning = false
                    }
                },
            )
        }
        item(key = "blacklist") {
            ListItem(
                headlineContent = { Text(stringResource(R.string.blacklist)) },
                supportingContent = {
                    Text(
                        "${pluralStringResource(R.plurals.rule_count, snapshot.rules.size, snapshot.rules.size)} · ${stringResource(R.string.songs_hidden, songCount(context, snapshot.hidden.size))}",
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                    )
                },
                leadingContent = { Icon(Icons.Rounded.Block, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(onClick = onOpenBlacklist),
            )
        }
        item(key = "note") {
            Text(
                stringResource(R.string.settings_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        }
        item(key = "version") {
            Text(
                stringResource(R.string.version_footer, stringResource(R.string.app_name), BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp))
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge.tabular())
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SchemeSwatch(label: String, scheme: ColorScheme, selected: Boolean, onClick: () -> Unit) {
    val emphasis by animateFloatAsState(if (selected) 1f else 0f, label = "swatch")
    val ring = MaterialTheme.colorScheme.primary
    Column(
        Modifier.width(80.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(64.dp)
                .graphicsLayer {
                    val s = 0.9f + 0.1f * emphasis
                    scaleX = s
                    scaleY = s
                }
                .drawBehind {
                    drawCircle(ring.copy(alpha = emphasis), style = Stroke(3.dp.toPx()))
                    val inset = 6.dp.toPx()
                    val arc = Size(size.width - inset * 2, size.height - inset * 2)
                    val topLeft = Offset(inset, inset)
                    drawCircle(scheme.background, radius = arc.width / 2)
                    drawArc(scheme.primary, 180f, 180f, useCenter = true, topLeft = topLeft, size = arc)
                    drawArc(scheme.secondary, 0f, 90f, useCenter = true, topLeft = topLeft, size = arc)
                    drawArc(scheme.tertiary, 90f, 90f, useCenter = true, topLeft = topLeft, size = arc)
                },
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.selected),
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(26.dp).clip(CircleShape).graphicsLayer { alpha = emphasis },
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
