package com.demircantv.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demircantv.app.R
import com.demircantv.app.ui.theme.Dtv
import com.demircantv.core.util.Search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What a list shows: the matches in the chosen group, then (while searching) those in other groups. */
data class Shown<T>(val inGroup: List<T>, val elsewhere: List<T>) {
    val isEmpty: Boolean get() = inGroup.isEmpty() && elsewhere.isEmpty()
    val all: List<T> get() = inGroup + elsewhere
}

/**
 * Filters [items] by group and by [query]. A search in a chosen group also lists what it finds
 * in the other groups, under its own heading, so nothing is missed because of the chip.
 */
fun <T> filterItems(items: List<T>, query: String, groupChosen: Boolean, inGroup: (T) -> Boolean, text: (T) -> String): Shown<T> {
    val words = Search.words(query)
    if (words.isEmpty()) return Shown(if (groupChosen) items.filter(inGroup) else items, emptyList())
    val hits = items.filter { Search.matches(words, text(it)) }
    if (!groupChosen) return Shown(hits, emptyList())
    val (here, there) = hits.partition(inGroup)
    return Shown(here, there)
}

/**
 * The filtered list, worked out off the main thread (lists hold up to tens of thousands of
 * entries) and, while typing, a moment after the last key.
 */
@Composable
fun <T> rememberShown(vararg keys: Any?, typing: Boolean, compute: () -> Shown<T>): Shown<T> {
    val first = remember { compute() } // at once, so a kept scroll position finds its rows
    val state = produceState(first, *keys) {
        if (typing) delay(SEARCH_DELAY_MS)
        value = withContext(Dispatchers.Default) { compute() }
    }
    return state.value
}

private const val SEARCH_DELAY_MS = 180L

/**
 * Group names without the part they all share: "Filmler | Aksiyon", "Filmler | Dram" → "Aksiyon",
 * "Dram". Only when most names start the same way.
 */
fun shortNames(names: Collection<String>): Map<String, String> {
    val prefixes = names.mapNotNull { name ->
        val cut = name.indexOfAny(charArrayOf('|', ':', '»', '/'))
        if (cut in 1..24) name.substring(0, cut + 1) else null
    }
    val common = prefixes.groupingBy { it }.eachCount().maxByOrNull { it.value }
    if (common == null || common.value < 3 || common.value < names.size * 0.6) return names.associateWith { it }
    return names.associateWith { name ->
        if (name.startsWith(common.key)) name.removePrefix(common.key).trim().ifEmpty { name } else name
    }
}

data class ChipItem(val key: String?, val label: String, val count: Int? = null)

/** A row of filter chips; with many groups, a "Gruplar" chip first opens the whole list. */
@Composable
fun ChipRow(items: List<ChipItem>, selected: String?, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    var listOpen by rememberSaveable { mutableStateOf(false) }
    val many = items.size > MANY_CHIPS
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        if (many) {
            item(key = "\u0000list") {
                Chip(on = false, onClick = { listOpen = true }) {
                    Icon(painterResource(R.drawable.ic_list), contentDescription = null, tint = Dtv.TextSoft)
                    Spacer(Modifier.width(6.dp))
                    Text("Gruplar · ${items.size}", color = Dtv.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        // The chosen chip comes right after "Tümü" etc. when it was picked from the list.
        items(items, key = { it.key ?: "\u0000all" }) { item ->
            val on = item.key == selected
            Chip(on = on, onClick = { onSelect(item.key) }) {
                Text(item.label, color = if (on) Dtv.AccentText else Dtv.TextSoft, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                item.count?.let {
                    Spacer(Modifier.width(6.dp))
                    Text("$it", color = if (on) Dtv.AccentText.copy(alpha = 0.75f) else Dtv.Muted, fontSize = 14.sp)
                }
            }
        }
    }
    if (listOpen) {
        GroupListDialog(items, selected, onSelect = { onSelect(it); listOpen = false }, onDismiss = { listOpen = false })
    }
}

private const val MANY_CHIPS = 8

@Composable
private fun Chip(on: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (on) Dtv.AccentSoft else Color.Transparent)
            .border(1.5.dp, if (on) Color.Transparent else Dtv.Line, RoundedCornerShape(24.dp))
            .semantics { selected = on }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) { content() }
}

/** Every group, with a search box: forty chips in one row are hard to find in. */
@Composable
private fun GroupListDialog(items: List<ChipItem>, current: String?, onSelect: (String?) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(items, query) {
        val words = Search.words(query)
        if (words.isEmpty()) items else items.filter { Search.matches(words, Search.text(listOf(it.label))) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dtv.Panel,
        modifier = Modifier.widthIn(max = 640.dp),
        title = { Text("Gruplar", color = Color.White, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchField(query, { query = it }, "Grup ara", Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(shown, key = { it.key ?: "\u0000all" }) { item ->
                        val on = item.key == current
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) Dtv.AccentSoft else Dtv.PanelHigh)
                                .semantics { selected = on }
                                .clickable { onSelect(item.key) }
                                .padding(horizontal = 16.dp),
                        ) {
                            Text(
                                item.label,
                                color = if (on) Dtv.AccentText else Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            item.count?.let { Text("$it", color = Dtv.Muted, fontSize = 15.sp) }
                        }
                    }
                    if (shown.isEmpty()) item { EmptyNote("Bu adla grup yok.") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kapat") } },
    )
}

/** Search box with a clear button. */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
        trailingIcon = if (query.isEmpty()) null else {
            { IconButton(onClick = { onQuery("") }) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Aramayı temizle") } }
        },
        singleLine = true,
        modifier = modifier,
    )
}

/** A quiet line where a list has nothing to show. */
@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = Dtv.Muted,
        fontSize = 16.sp,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
    )
}

/** "Diğer gruplarda · 3" above the matches outside the chosen group. */
@Composable
fun ElsewhereHeading(count: Int) {
    Text(
        "Diğer gruplarda · $count",
        color = Dtv.Muted,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp, start = 4.dp),
    )
}
