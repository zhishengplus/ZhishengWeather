# 资源说明

本清单适用于枳生天气 Android 0.1.7（20261219）历史源码快照。项目代码的许可不代替第三方数据、字体、品牌或图片的授权。

## 已附说明

- Meteocons 与 Phosphor：见 THIRD_PARTY_NOTICES.md 中的原作者、来源和 MIT 许可。
- GeoNames：用于离线地名与检索数据。见 app/src/main/assets/geo/local_places-manifest.json 与 app/src/main/assets/licenses/geonames.txt。
- JetBrains Mono：见 docs/licenses/LICENSE_JetBrainsMono.txt。ICU 汉字检索映射见 docs/licenses/icu-place-han-folding.txt。
- lunar-java、commons-suncalc 与其他随附许可见 app/src/main/assets/licenses/。构建所需的其他依赖由 Gradle 解析；没有随此源码分发编译所得应用或依赖缓存。

## 不随源码提供的内容

1. 离线区域边界和雷达地图轮廓：不包含 boundaries.bin、china_boundaries.geojson、world_borders.geojson、world_coastline.geojson。对应代码允许缺省图层，未用模拟边界代替。
2. 品牌与图像：不提供官方启动图、角色、表情、壁纸、专属场景和组件预览原图等美术资源。保留 60 张基于 Meteocons 的天气图标。缺省资源使用天气图标、简化渐变色和透明层，映射关系见 app/src/main/res/values/archive_drawables.xml。原项目名称、品牌、界面设计和文案不因代码许可而另行授权，引用时请注明出处。
3. 在线服务：第三方天气、地理编码和地图服务各自可能有授权、额度或使用范围限制。源码不提供服务额度，也不授予第三方接口使用权。

如果打算分发自己的应用，请使用有权使用的名称、图标、图片和数据，并保留各项必要的版权与许可说明。
