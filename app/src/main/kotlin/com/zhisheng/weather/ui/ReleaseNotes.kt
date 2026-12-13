package com.zhisheng.weather.ui

internal data class ReleaseNote(val title: String, val detail: String)
internal data class ReleaseNotesSection(val title: String, val notes: List<ReleaseNote>)

internal val WhatsNewSections = listOf(
    ReleaseNotesSection("天气与预报", listOf(
        ReleaseNote("霞光时刻", "在首页打开「霞光时刻」，拖动时间轴，看日出、日落前后的光影。观赏建议会结合当地的云量、能见度和降水预报。"),
        ReleaseNote("短时降水", "点开首页的「短时降水」，沿时间轴查看各时段的雨雪强度。逐时预报里，水滴旁的百分数表示该小时的降水概率。"),
        ReleaseNote("天气氛围", "云随风缓缓飘动。下雨时，水珠沿屏幕滑落。遇到雷暴，云间偶尔会闪过一道电光。风、雾、雪和冰雹也有各自的动效。"),
        ReleaseNote("天气预警", "同一预警的重复消息会合并，已解除或过期的预警会移出列表。首页最多列出三条，有更多时可以展开。"),
    )),
    ReleaseNotesSection("桌面与日历", listOf(
        ReleaseNote("时日预报", "一张桌面小组件就能看逐时天气和未来两天的预报。长按桌面空白处，在小组件列表里找到「枳生天气」，可选澄空或经典终端样式。"),
        ReleaseNote("形色", "在桌面小组件列表添加「枳生天气 · 形色」。抬眼可看当前城市、温度和天气，组件的轮廓会随天气变化。"),
        ReleaseNote("天气月历", "把「天气月历」放到桌面，点一个日期，就能在万年历里查看农历、节气和当天已有的天气预报。"),
        ReleaseNote("动态壁纸", "天光随太阳的位置变化。除了温度，还可以选择在壁纸上显示湿度、降水概率、空气质量和风速。"),
    )),
)
