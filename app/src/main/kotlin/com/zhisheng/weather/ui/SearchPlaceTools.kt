package com.zhisheng.weather.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.data.manualWeatherPlace
import com.zhisheng.weather.model.City
import com.zhisheng.weather.data.LocalPlaces
import androidx.compose.ui.platform.LocalContext
import com.zhisheng.weather.ui.components.WeatherOverlayDialog
import com.zhisheng.weather.ui.theme.LocalZhishengPalette
import com.zhisheng.weather.ui.theme.zhishengDialogPanel

@Composable
internal fun SearchPlaceTools(onQueryChanged: (String) -> Unit, onPick: (City) -> Unit) {
    val p = LocalZhishengPalette.current
    val context = LocalContext.current
    var browsing by rememberSaveable { mutableStateOf(false) }
    var province by rememberSaveable { mutableStateOf("") }
    var coordinates by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth()) {
        TextButton(onClick = { browsing = true; province = "" }, modifier = Modifier.weight(1f)) { Text("按省市浏览", color = p.mint) }
        TextButton(onClick = { coordinates = true }, modifier = Modifier.weight(1f)) { Text("用经纬度添加", color = p.mint) }
    }
    if (browsing) WeatherOverlayDialog(onDismiss = { browsing = false }, maxWidth = 420.dp) { modifier ->
        val choices by produceState(emptyList<String>(), province) {
            value = emptyList()
            value = LocalPlaces.areas(context, province.ifBlank { null })
        }
        fun choose(term: String) { browsing = false; onQueryChanged(term) }
        Column(modifier.heightIn(max = 520.dp).zhishengDialogPanel(glass = true).padding(16.dp)) {
            Text(province.ifBlank { "选择省份" }, color = p.text, style = MaterialTheme.typography.titleMedium)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                if (province.isNotEmpty()) item {
                    Text("全省 / 全地区", Modifier.fillMaxWidth().clickable { choose(province) }.padding(vertical = 16.dp), color = p.mint)
                }
                items(choices.size) { index ->
                    val area = choices[index]
                    Text(area, Modifier.fillMaxWidth().clickable {
                        if (province.isBlank()) province = area else choose(listOf(province, area).distinct().joinToString(" "))
                    }.padding(vertical = 16.dp), color = p.text)
                }
            }
            TextButton(onClick = { if (province.isEmpty()) browsing = false else province = "" }) { Text("返回", color = p.textSecondary) }
        }
    }
    if (coordinates) ManualPlaceDialog(onDismiss = { coordinates = false }, onPick = { coordinates = false; onPick(it) })
}

@Composable
internal fun ManualPlaceDialog(onDismiss: () -> Unit, onPick: (City) -> Unit) {
    WeatherOverlayDialog(onDismiss, maxWidth = 460.dp) { modifier ->
        ManualPlacePanel(onDismiss, onPick, modifier)
    }
}

@Composable
internal fun ManualPlacePanel(onDismiss: () -> Unit, onPick: (City) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalZhishengPalette.current
    var name by rememberSaveable { mutableStateOf("") }
    var lat by rememberSaveable { mutableStateOf("") }
    var lon by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf("WGS84") }
    var attempted by rememberSaveable { mutableStateOf(false) }
    val city = manualWeatherPlace(name, lat, lon, system)
    Column(modifier.zhishengDialogPanel(glass = true).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("自定义天气地点", color = p.text, style = MaterialTheme.typography.titleLarge)
        Text("无需定位权限。输入地图提供的坐标，并选择对应坐标系；天气精细程度仍取决于天气源。", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("地点名称") }, singleLine = true)
        OutlinedTextField(lat, { lat = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("纬度（−90 至 90）") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
        OutlinedTextField(lon, { lon = it.take(24) }, Modifier.fillMaxWidth(), label = { Text("经度（−180 至 180）") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
        VistaSettingsChoices(listOf("GPS / WGS84" to "WGS84", "高德 / GCJ02" to "GCJ02", "百度 / BD09" to "BD09"), system, { system = it })
        if (attempted && city == null) Text("请填写地点名和有效的经纬度，使用小数点，勿填写度分秒。", color = p.red, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onDismiss) { Text("取消", color = p.textSecondary) }
            Button(onClick = { attempted = true; city?.let(onPick) }) { Text("添加地点") }
        }
    }
}
