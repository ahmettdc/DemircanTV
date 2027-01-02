package com.demircantv.app.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ListItem
import androidx.tv.material3.Text
import com.demircantv.app.data.Updater
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.SettingsSection
import com.demircantv.app.ui.tablet.Section
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library

/**
 * Ayarlar with a remote: the sections on the left, the one in focus opens on the right at once
 * (no OK needed), so ▲▼ looks through them and ▶ goes into one. The sections' own switches and
 * buttons carry the focus frame (see FocusRing).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TvSettings(vm: MainViewModel, lib: Library, modifier: Modifier) {
    val update by vm.updater.state.collectAsStateWithLifecycle()
    val section = vm.settingsSection ?: SettingsSection.LISTS
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.width(260.dp).fillMaxHeight().focusRestorer(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // "Eşitleme" comes with the pairing (step 3).
            items(SettingsSection.entries.filter { it != SettingsSection.SYNC }, key = { it.name }) { s ->
                ListItem(
                    selected = s == section,
                    onClick = { vm.settingsSection = s },
                    modifier = Modifier.onFocusChanged { if (it.isFocused) vm.settingsSection = s },
                    headlineContent = { Text(s.title, maxLines = 1) },
                    supportingContent = {
                        Text(
                            if (s == SettingsSection.ABOUT && update is Updater.State.Ready) "Yeni sürüm hazır" else s.subtitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            color = if (s == SettingsSection.ABOUT && update is Updater.State.Ready) Dtv.Accent else androidx.compose.ui.graphics.Color.Unspecified,
                        )
                    },
                )
            }
        }
        Section(vm, lib, section, back = null, Modifier.weight(1f).fillMaxHeight().padding(bottom = 8.dp))
    }
}
