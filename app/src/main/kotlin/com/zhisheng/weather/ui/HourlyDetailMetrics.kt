package com.zhisheng.weather.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zhisheng.weather.ui.theme.ZhishengCardBorder
import com.zhisheng.weather.ui.theme.ZhishengTextSecondary
import com.zhisheng.weather.ui.theme.ZhishengTextTertiary
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 逐时详情的指标口径：旧版「天气详情」按分类展示的文案在此落地。
 * 每张指标卡除读数与曲线外，还带一段「信息摘要」（本日区间 + 建议）与「关于该指标」说明，
 * 口径与旧版天气详情页一致；数据源未提供昨日同期值时如实说明，不做估算。
 */
internal enum class DetailMetricKind(
    val title: String,
    val about: String,
) {
    FEELS_LIKE(
        "体感温度",
        "体感温度综合气温、湿度、风速和日照估算人体感受，常用单位为摄氏度。舒适度根据当前体感温度判断：偏高时及时补水、防晒，偏低时添衣并注意风寒；极端冷热时应减少长时间户外活动。",
    ),
    AIR_QUALITY(
        "空气质量",
        "空气质量指数（AQI）把 PM2.5、PM10、臭氧等污染物浓度换算成单一指数，数值越大污染越重：0–50 优、51–100 良、101–150 轻度、151–200 中度、201–300 重度、300 以上严重。不同地区口径可能不同，跨城市比较前先确认标准。",
    ),
    UV(
        "紫外线",
        "紫外线指数（UVI）反映太阳紫外线对皮肤的潜在伤害，单位为无量纲指数。0–2 为低，3–5 为中等，6–7 为高，8–10 很高，11 以上极高。达到 3 级应使用防晒、遮阳帽或墨镜，正午尽量减少暴晒。",
    ),
    WIND(
        "风力",
        "风力表示近地面空气运动速度，常用单位为 km/h 或风力等级；阵风是短时最大风速。风速超过 20km/h 骑行需更谨慎，超过 39km/h 应远离广告牌和临时搭建物，高空及水上活动需避风。",
    ),
    PRESSURE(
        "气压",
        "气压是单位面积空气柱的压力，常用单位 hPa。海平面附近常见约 1013hPa，但会随海拔不同而变化。气压快速升降常伴随天气变化；部分敏感人群可能感到不适，应保证休息并留意预警。",
    ),
    VISIBILITY(
        "能见度",
        "能见度是能清晰辨认目标的最大距离，常用单位为 km。低于 1km 属于低能见度，驾车应减速、开启灯光并增大车距；5km 以下需留意雾、霾或降水，高速及水上出行宜提前规划。",
    ),
    HUMIDITY(
        "湿度",
        "相对湿度表示空气接近饱和的程度，单位为百分比。40%–60% 通常较舒适；过低会令皮肤和呼吸道干燥，过高则闷热、衣物不易干。持续高湿时应加强通风、防潮和除霉。",
    );

    /** 该指标的通俗等级，用于卡头读数与摘要收尾。 */
    fun level(value: Double?): String {
        if (value == null || !value.isFinite()) return "暂无等级"
        return when (this) {
            FEELS_LIKE -> when {
                value <= -10 -> "严寒"
                value <= 0 -> "寒冷"
                value <= 10 -> "偏冷"
                value <= 18 -> "微凉"
                value <= 26 -> "舒适"
                value <= 32 -> "偏热"
                value <= 38 -> "炎热"
                else -> "酷热"
            }
            AIR_QUALITY -> when {
                value <= 50 -> "优"
                value <= 100 -> "良"
                value <= 150 -> "轻度污染"
                value <= 200 -> "中度污染"
                value <= 300 -> "重度污染"
                else -> "严重污染"
            }
            UV -> when {
                value <= 2 -> "很弱"
                value <= 5 -> "中等"
                value <= 7 -> "强"
                value <= 10 -> "很强"
                else -> "极强"
            }
            WIND -> when {
                value < 12 -> "微风"
                value < 20 -> "和风"
                value < 39 -> "风感明显"
                else -> "较强"
            }
            PRESSURE -> when {
                value < 1000 -> "偏低"
                value > 1025 -> "偏高"
                else -> "平稳"
            }
            VISIBILITY -> when {
                value < 1 -> "较低"
                value < 5 -> "一般"
                else -> "良好"
            }
            HUMIDITY -> when {
                value < 30 -> "偏干"
                value > 80 -> "偏湿"
                else -> "舒适"
            }
        }
    }

    /** 选中时刻的行动建议，与旧版天气详情的口径一致。 */
    fun advice(value: Double?): String {
        if (value == null || !value.isFinite()) return "暂未获取到该时段预测，请稍后刷新。"
        return when (this) {
            FEELS_LIKE -> when {
                value <= -10 -> "体感严寒，尽量减少户外停留并做好防寒。"
                value <= 0 -> "体感寒冷，外出注意防风保暖。"
                value <= 10 -> "体感偏冷，添一件外套更稳妥。"
                value <= 18 -> "微凉，早晚可加一层薄外套。"
                value <= 26 -> "体感舒适，适合正常安排出行。"
                value <= 32 -> "体感偏热，注意补水并避开正午暴晒。"
                value <= 38 -> "体感炎热，减少长时间户外活动。"
                else -> "体感酷热，谨防中暑并及时补水。"
            }
            AIR_QUALITY -> when {
                value <= 50 -> "空气良好，可正常安排户外活动。"
                value <= 100 -> "敏感人群减少长时间户外活动即可。"
                value <= 150 -> "敏感人群应减少户外停留，注意呼吸道不适。"
                value <= 200 -> "减少户外活动，必要时佩戴口罩。"
                value <= 300 -> "避免户外活动，保持室内通风与净化。"
                else -> "健康人群也应留在室内，谨防呼吸系统加重。"
            }
            UV -> when {
                value >= 8 -> "防晒强度拉满，避开长时间直晒。"
                value >= 5 -> "外出做好防晒，午间尽量走阴凉处。"
                value >= 3 -> "日常防晒即可，别忘了补涂。"
                else -> "紫外线较弱，按需进行日常防护。"
            }
            WIND -> when {
                value >= 39 -> "风力较强，远离临时搭建物和高空坠物。"
                value >= 20 -> "风感明显，骑行和高空活动请注意安全。"
                else -> "风力平稳，适合正常安排出行。"
            }
            PRESSURE -> "气压变化较快时，敏感人群可适当放慢活动节奏。"
            VISIBILITY -> when {
                value < 1 -> "能见度较低，驾车请减速并开启灯光。"
                value < 5 -> "视野一般，出行请留意道路情况。"
                else -> "视野良好，可正常安排出行。"
            }
            HUMIDITY -> when {
                value >= 80 -> "空气偏潮湿，注意通风与衣物干燥。"
                value <= 30 -> "空气较干燥，建议及时补水保湿。"
                else -> "湿度适宜，体感相对舒适。"
            }
        }
    }
}

/** 信息摘要：本日有效区间 + 数据源未提供昨日同期 + 建议，绝不估算缺失值。 */
internal fun detailMetricSummary(
    kind: DetailMetricKind,
    values: List<Double?>,
    display: (Double) -> String,
): String {
    val valid = values.filterNotNull().filter { it.isFinite() }
    if (valid.isEmpty()) return "本日暂未取得${kind.title}数据，请稍后刷新。"
    val min = valid.min()
    val max = valid.max()
    val range = if (abs(max - min) < 0.05) display(min)
    else "${display(min)}–${display(max)}"
    return "本日${kind.title}范围 $range，选中天气源未提供昨日同期数据。${kind.advice(max)}"
}

/** 卡片底部两段说明：信息摘要 + 关于该指标。放在图表之后，不抢占读数视线。 */
@Composable
internal fun MetricFootnotes(
    kind: DetailMetricKind,
    values: List<Double?>,
    display: (Double) -> String = { it.roundToInt().toString() },
) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(6.dp))
        Spacer(Modifier.fillMaxWidth().padding(vertical = 7.dp).height(1.dp)
            .background(ZhishengCardBorder.copy(alpha = .55f)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("信息摘要", color = ZhishengTextTertiary, style = MaterialTheme.typography.labelSmall)
            Text(
                detailMetricSummary(kind, values, display),
                color = ZhishengTextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("关于该指标", color = ZhishengTextTertiary, style = MaterialTheme.typography.labelSmall)
            Text(kind.about, color = ZhishengTextTertiary, style = MaterialTheme.typography.bodySmall)
        }
    }
}