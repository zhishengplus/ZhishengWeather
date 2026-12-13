package com.zhisheng.weather.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.R
import com.zhisheng.weather.data.CityRepository
import com.zhisheng.weather.data.PlaceSearchUpdate
import com.zhisheng.weather.data.PlaceFailure
import com.zhisheng.weather.model.City
import com.zhisheng.weather.model.regionLabel
import com.zhisheng.weather.ui.components.PhosphorIcon
import com.zhisheng.weather.ui.theme.LocalZhishengChrome
import com.zhisheng.weather.ui.theme.ZhishengMint
import com.zhisheng.weather.ui.theme.ZhishengOrange
import com.zhisheng.weather.ui.theme.ZhishengText
import com.zhisheng.weather.ui.theme.ZhishengTextSecondary
import com.zhisheng.weather.ui.theme.ZhishengTextTertiary
import com.zhisheng.weather.ui.theme.isPhosphorVista
import com.zhisheng.weather.ui.theme.zhishengCompactPanel
import com.zhisheng.weather.ui.theme.zhishengScreen
import kotlinx.coroutines.flow.Flow

/** Each text edit gets its own state holder so late callbacks cannot overwrite a newer query. */
@Composable
internal fun rememberPlaceSearch(query: String, submission: Int,
    lookup: (String, Boolean) -> Flow<PlaceSearchUpdate> = CityRepository::searchPlaces): PlaceSearchUpdate {
    val term = query.trim()
    val state = remember(term, submission) { mutableStateOf(PlaceSearchUpdate(searching = term.isNotEmpty())) }
    LaunchedEffect(term, submission) { lookup(term, submission != 0).collect { state.value = it } }
    return state.value
}

@Composable
fun SearchScreen(onCityPicked: (City) -> Unit, onBack: () -> Unit) {
    LiveSearchScreen(onCityPicked, onBack)
}

@Composable
internal fun LiveSearchScreen(onCityPicked: (City) -> Unit, onBack: () -> Unit,
    lookup: (String, Boolean) -> Flow<PlaceSearchUpdate> = CityRepository::searchPlaces) {
    var query by rememberSaveable { mutableStateOf("") }
    var submission by remember(query.trim()) { mutableStateOf(0) }
    val state = rememberPlaceSearch(query, submission, lookup)
    SearchScreenContent(query, state, submission != 0, { query = it.take(120) }, { submission++ }, onCityPicked, onBack)
}

/** The same production surface is rendered in the native layout checks with offline fixtures. */
@Composable
internal fun SearchScreenContent(query: String, state: PlaceSearchUpdate, submitted: Boolean, onQueryChanged: (String) -> Unit,
    onSearch: () -> Unit, onCityPicked: (City) -> Unit, onBack: () -> Unit) {
    val chrome = LocalZhishengChrome.current
    val canSubmit = query.isNotBlank() && (!submitted || !state.searching)
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    fun dismissKeyboard() { focus.clearFocus(force = true); keyboard?.hide() }
    Box(Modifier.fillMaxSize().zhishengScreen().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column(Modifier.align(Alignment.TopCenter).fillMaxHeight().widthIn(max = chrome.contentMaxWidth)
            .fillMaxWidth().padding(horizontal = if (isPhosphorVista) chrome.pagePadding else 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(onClick = { dismissKeyboard(); onBack() }) {
                    if (isPhosphorVista) PhosphorIcon(R.drawable.ph_arrow_left, "返回", Modifier.size(24.dp), ZhishengText)
                    else Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = ZhishengOrange)
                }
                Text("添加地点", style = MaterialTheme.typography.titleLarge, color = ZhishengText)
            }
            OutlinedTextField(value = query, onValueChange = onQueryChanged,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                placeholder = { Text("城市、区县、街道或地点", color = ZhishengTextTertiary) },
                leadingIcon = {
                    androidx.compose.material3.IconButton(enabled = canSubmit, onClick = { dismissKeyboard(); onSearch() }) {
                        PhosphorIcon(R.drawable.ph_magnifying_glass, com.zhisheng.weather.i18n.uiText("搜索"), Modifier.size(22.dp), ZhishengMint)
                    }
                },
                trailingIcon = if (query.isNotEmpty()) ({ androidx.compose.material3.IconButton(onClick = { onQueryChanged("") }) {
                    PhosphorIcon(R.drawable.ph_x, "清空搜索", Modifier.size(20.dp), ZhishengTextSecondary)
                } }) else null,
                singleLine = true, shape = chrome.compactShape,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { dismissKeyboard(); if (canSubmit) onSearch() }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ZhishengMint,
                    unfocusedBorderColor = ZhishengTextTertiary.copy(alpha = 0.35f),
                    focusedTextColor = ZhishengText, unfocusedTextColor = ZhishengText, cursorColor = ZhishengMint))
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (query.isBlank()) item {
                    SearchPlaceTools(onQueryChanged, onCityPicked)
                }
                if (state.failure != null) item {
                    SearchMessage(if (state.failure == PlaceFailure.CONFIG_CHANGED) "接入设置已变化，请重试"
                        else if (state.results.isEmpty()) "暂时无法连接地点服务" else "在线服务暂不可用，本地结果仍可选择", ZhishengTextSecondary)
                    androidx.compose.material3.TextButton(onClick = onSearch, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("重试", color = ZhishengMint)
                    }
                }
                if (state.searching && state.results.isEmpty()) item { SearchMessage("正在查找…", ZhishengTextSecondary) }
                if (query.isNotBlank() && state.results.isEmpty() && !state.searching && state.failure == null) item {
                    SearchMessage(if (submitted) CityRepository.searchAdvice(query) else "本地没有匹配地点，按搜索查找更多地点", ZhishengTextSecondary)
                }
                items(state.results.size, key = { state.results[it].locationKey }) { index ->
                    val city = state.results[index]
                    SearchResultRow(city) { dismissKeyboard(); onCityPicked(it) }
                }
                item {
                    Text("地名数据：GeoNames · CC BY 4.0", Modifier.fillMaxWidth().clickable {
                        runCatching { uri.openUri("https://www.geonames.org/") }
                    }.padding(vertical = 12.dp), style = MaterialTheme.typography.labelSmall, color = ZhishengTextTertiary)
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(city: City, onCityPicked: (City) -> Unit) {
    val address = city.coordinateKind == com.zhisheng.weather.model.CoordinateKind.PLACE ||
        city.coordinateKind == com.zhisheng.weather.model.CoordinateKind.DEVICE ||
        (city.coordinateKind == com.zhisheng.weather.model.CoordinateKind.UNKNOWN && city.isPreciseLocation)
    val primary = if (address) city.street ?: city.name else city.name
    val secondary = if (address) {
        listOf(city.name, city.affiliation).filter(String::isNotBlank).distinct().joinToString(" · ")
    } else city.affiliation
    val locationContext = listOf(city.regionLabel(), secondary).filter(String::isNotBlank).distinct().joinToString(" · ")
    Column {
        Row(
            Modifier.fillMaxWidth()
                .then(if (isPhosphorVista) Modifier else Modifier.zhishengCompactPanel())
                .clickable { onCityPicked(city) }
                .heightIn(min = 76.dp)
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPhosphorVista) {
                PhosphorIcon(if (city.coordinateKind == com.zhisheng.weather.model.CoordinateKind.DEVICE) R.drawable.ph_crosshair else R.drawable.ph_map_pin,
                    null, Modifier.size(24.dp), ZhishengTextSecondary)
            } else {
                PhosphorIcon(R.drawable.ph_map_pin, null, Modifier.size(20.dp), ZhishengOrange)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(primary, style = MaterialTheme.typography.titleSmall, color = ZhishengText)
                if (locationContext.isNotBlank()) Text(locationContext, style = MaterialTheme.typography.labelSmall, color = ZhishengTextSecondary)
                Text(
                    "${city.coordinateLabel}\n${Fmt.coordinateDetails(city.latitude, city.longitude)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhishengTextTertiary,
                )
            }
            if (isPhosphorVista) {
                PhosphorIcon(R.drawable.ph_plus, "添加$primary", Modifier.size(21.dp), ZhishengMint)
            } else {
                Text("[+]", style = MaterialTheme.typography.labelMedium, color = ZhishengMint)
            }
        }
        if (isPhosphorVista) HorizontalDivider(color = ZhishengTextTertiary.copy(alpha = 0.20f), thickness = 1.dp)
    }
}

@Composable
private fun SearchMessage(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp), style = MaterialTheme.typography.bodyMedium, color = color)
}
