# StockWidget · 行情小组件

根据原机 Debug APK 重建并持续优化的 Android Studio 工程，非原始 Kotlin 源码。原包名为 `com.example.myapplication`，本工程包名与工程名统一为 `com.example.stockwidget`，独立安装，数据不共享。旧签名私钥不在 APK 中。请保留原应用，确认新版可用后再决定是否迁移。

## 构建

Android Studio 打开此目录，使用内置 JDK 和 Android SDK 36。最低 Android 15（API 35）。命令行示例：

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

输出：`app/build/outputs/apk/debug/app-debug.apk`。安装后从桌面小组件列表添加 **行情小组件**。实机需核对：首次加载、增删与拖动、浅色/深色切换、手动刷新、断网缓存、息屏后自动刷新。半小时为非精确间隔，受系统省电策略影响。

## 调试入口

- 在 Android Studio 打开 `StockWidget/` 根目录，选择 `app` 运行配置。应用 ID 为 `com.example.stockwidget`，与旧版独立安装，不会继承旧版自选或缓存。
- `app/src/main/java/com/example/stockwidget/`：`MainActivity.kt` 管理自选、搜索与颜色模式，`MyWidget.kt` 负责桌面展示和定时刷新，`SinaFinanceApi.kt` 请求并解析行情，`StockFormatting.kt` 处理名称、涨跌方向和时间显示，`StockPreferences.kt` 保存设置和缓存。
- 界面布局：`app/src/main/res/layout/activity_main.xml` 和 `widget_layout.xml`。测试：`app/src/test/java/com/example/stockwidget/`。
- 颜色模式：从未手动切换时跟随系统深浅色；操作主界面顶部开关后，以用户最后一次显式选择为准。
- 小组件以 2×2 为主场景：只显示 1–2 只股票时隐藏空行；全角名称规范化并自适应字号；外汇不重复显示代码；零涨跌使用中性灰色；刷新时间遵循手机设置的 12/24 小时制（12 小时制使用 AM/PM，24 小时制使用 HH:mm）；点击组件主体打开主界面，点击右上角按钮刷新。

## 还原范围

- 从 APK 解码布局、主题色、图标、背景和小组件描述文件；初次加载用 `--` 代替示例价格。
- 参照 DEX 重写主界面、搜索与自选、SharedPreferences、RemoteViews、AlarmManager 和新浪财经接口。最多三条自选，搜索支持沪深、港股和五种外汇；美股代码用于原版默认项，不提供美股搜索。
- 与原版的差异：改用 HTTPS 合并请求、按代码而非行号匹配缓存，处理搜索返回的市场前缀、默认美股和港股字段。港股按最新成交价和昨收计算涨跌幅，可能与旧版买价和开盘价的结果不同。行情提供方可能延迟或改变字段。
- 原始 APK、校验和、JADX 输出在工程外的 `../MyApplication-recovery/`。没有从手机复制自选或其他应用数据。源码压缩包不包含签名、构建缓存或反编译产物。
