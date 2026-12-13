package com.zhisheng.weather.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.ui.theme.*

internal const val SERVICE_PRIVACY_NOTICE = """枳生天气 · 历史源码版说明

城市与天气
可以手动选择城市。随包地名支持离线搜索；在线查询时，天气、地理、地图和图片服务可能收到搜索词、城市、坐标、设备联网信息等。请留意所选服务的使用规则和隐私说明。

定位与个人接入
系统定位需要授权；不开启也可以手动选城。地址可能由系统地理编码服务或您自行配置的地图服务解析。历史源码版没有连接官方的共享位置、徽章、统计、诊断上传或公告服务。

台风与地图
台风资料来自浙江省水利厅台风路径实时发布系统。配置天地图后，底图会按地图范围请求瓦片。地图服务可收到 IP 地址等网络信息。

本机数据
应用在本机保存设置、城市和缓存。自行配置的服务可能产生费用；请妥善管理您的授权信息。"""

@Composable
internal fun ServicePrivacyDialog(onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = zhishengOverlayColor(),
        title = { com.zhisheng.weather.ui.HighRefreshDialogContent(); Text("隐私说明", color = ZhishengText) },
        text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            Text(SERVICE_PRIVACY_NOTICE, color = ZhishengTextSecondary)
        } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了", color = ZhishengMint) } })
}
