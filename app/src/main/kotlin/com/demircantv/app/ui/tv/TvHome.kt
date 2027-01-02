package com.demircantv.app.ui.tv

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.NavigationDrawerScope
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.rememberDrawerState
import com.demircantv.app.R
import com.demircantv.app.data.Updater
import com.demircantv.app.ui.HomeTab
import com.demircantv.app.ui.MainViewModel
import com.demircantv.app.ui.tablet.GuideTab
import com.demircantv.app.ui.tablet.MoviesTab
import com.demircantv.app.ui.tablet.SeriesTab
import com.demircantv.app.ui.tablet.SettingsScreen
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.library.Library

/** The TV's own colours for tv-material: focus turns a row light, with dark text on it. */
private val tvColors = darkColorScheme(
    primary = Dtv.Accent,
    onPrimary = Dtv.OnAccent,
    background = Dtv.Ground,
    onBackground = Dtv.Text,
    surface = Dtv.Panel,
    onSurface = Dtv.Text,
    surfaceVariant = Dtv.PanelHigh,
    onSurfaceVariant = Dtv.TextSoft,
    inverseSurface = Color(0xFFF1F4F6),
    inverseOnSurface = Dtv.OnAccent,
    secondaryContainer = Dtv.AccentSoft,
    onSecondaryContainer = Color.White,
)

@Composable
fun TvTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = tvColors, content = content)

/** Edges a TV may cut off (overscan): 48 dp at the sides, 27 dp at the top and bottom. */
internal val TV_SIDE = 48.dp
internal val TV_TOP = 27.dp

/**
 * The TV's home (stage 2, step 1): a drawer on the left that opens when the focus reaches it, and
 * the tab beside it. Canlı TV has its own remote-control screen; the other tabs are still the
 * tablet's for now.
 */
@Composable
fun TvHome(vm: MainViewModel) {
    val library by vm.library.collectAsStateWithLifecycle()
    val lib = library ?: Library.EMPTY
    val update by vm.updater.state.collectAsStateWithLifecycle()
    val tabs = rememberSaveableStateHolder()
    TvTheme {
        NavigationDrawer(
            drawerContent = { _ ->
                Column(
                    Modifier.fillMaxHeight().background(Dtv.Rail).padding(vertical = TV_TOP, horizontal = 12.dp).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TabItem(vm, HomeTab.LIVE, R.drawable.ic_tv, "Canlı TV")
                    TabItem(vm, HomeTab.MOVIES, R.drawable.ic_movie, "Filmler")
                    TabItem(vm, HomeTab.SERIES, R.drawable.ic_series, "Diziler")
                    TabItem(vm, HomeTab.GUIDE, R.drawable.ic_guide, "Rehber")
                    Spacer(Modifier.weight(1f))
                    TabItem(vm, HomeTab.SETTINGS, R.drawable.ic_settings, if (update is Updater.State.Ready) "Ayarlar · yeni sürüm" else "Ayarlar")
                }
            },
            drawerState = rememberDrawerState(DrawerValue.Closed),
        ) {
            Box(Modifier.fillMaxSize().background(Dtv.Ground)) {
                tabs.SaveableStateProvider(vm.tab.name) {
                    when (vm.tab) {
                        HomeTab.LIVE -> TvLiveScreen(vm, lib, Modifier.fillMaxSize().padding(start = 16.dp, end = TV_SIDE, top = TV_TOP, bottom = TV_TOP))
                        HomeTab.MOVIES -> MoviesTab(vm, lib, Modifier.fillMaxSize().padding(end = TV_SIDE - 16.dp, top = TV_TOP - 12.dp))
                        HomeTab.SERIES -> SeriesTab(vm, lib, Modifier.fillMaxSize().padding(end = TV_SIDE - 16.dp, top = TV_TOP - 12.dp))
                        HomeTab.GUIDE -> GuideTab(vm, lib, Modifier.fillMaxSize().padding(end = TV_SIDE - 16.dp, top = TV_TOP - 12.dp))
                        HomeTab.SETTINGS -> SettingsScreen(vm, lib, Modifier.fillMaxSize().padding(end = TV_SIDE - 16.dp, top = TV_TOP - 12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigationDrawerScope.TabItem(vm: MainViewModel, tab: HomeTab, @DrawableRes icon: Int, label: String) {
    NavigationDrawerItem(
        selected = vm.tab == tab,
        onClick = { vm.tab = tab },
        leadingContent = { Icon(painterResource(icon), contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(24.dp)) },
    ) { Text(label) }
}
