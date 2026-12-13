# 枳生天气 · Android 历史源码

**0.1.7 · 20261219 · 2026 年 11 月 20 日**

这是 0.1.7 在发布当日更新后的客户端源码快照。第一版的内部版本号是 20261218，这份使用同日修订的 20261219。它不是当前版本，也不能用于重建正式发行包。

## 运行

使用 JDK 17，安装 Android SDK Platform 34 和 Android SDK Build-Tools 34.0.0。可通过 Android Studio 导入项目根目录，或设置 ANDROID_HOME 后运行：

~~~
# Windows PowerShell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug

# macOS / Linux
sh ./gradlew :app:testDebugUnitTest :app:assembleDebug
~~~

首次构建需要能下载公开依赖。Gradle Wrapper 使用 8.10.2，Android Gradle Plugin 为 8.5.2，Kotlin 为 2.0.21。使用已经准备好的本机缓存时可加 --offline；若缓存来自可选镜像，请在本机 local.properties 中设置 repo.mirror=aliyun。

构建产物在 app/build/outputs/apk/debug/。最低 Android 8.0；包含 arm64-v8a 和 armeabi-v7a 两种原生库。调试版使用本机生成的调试签名，release 构建默认不签名。

## 与正式版本的区别

- 包名为 com.zhisheng.weather.archive219，桌面名称附带 219。它与正式应用隔离，不读取或迁移正式应用的收藏、设置和凭据。
- 保留天气查询、逐时与多日预报、天气场景、地图、小组件等客户端源码。没有徽章、收藏模型、社区数据、在线活动、官方公告、应用更新下载或向开发者服务器上报的功能。
- 启动图、角色、壁纸、氛围贴图和小组件预览使用简化替代资源。没有随附行政区边界与海岸线图层，部分地图预览和离线区域匹配与正式版不同。
- 定位使用系统能力或自行配置的个人服务。不开定位也可以手动选城。可选的数据源可能需要独立授权，不能保证历史接口仍然可用。
- 不附送服务账号或密钥。小米天气默认不启用，自动模式使用其他可用来源。天地图底图和小米数据源仅在获得相应授权后使用；可将 local.properties.example 的所需字段加入本机 local.properties。请勿覆盖已有的 SDK 路径。
- 和风、彩云等个人服务按应用设置里的说明自行接入。不要把服务器私钥或其他不应下发的秘密放进应用。构建时注入客户端的值可以从 APK 中读出。

## 许可与素材

如果你打算维护自己的分支，请另设唯一的 applicationId、名称和图标，用自己的签名密钥；需要更新功能时，自建更新清单与下载渠道并验证来源。这份快照没有连接正式应用的更新服务，也不应与正式客户端混用。

代码保留历史版本的 [LICENSE](LICENSE)。第三方软件、数据和素材另见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与 [资源说明](ARCHIVE-NOTICES.md)。项目名称用于说明这份源码的来源，并不表示其衍生应用得到官方认可。
