# StockWidget · 行情小组件

StockWidget（行情小组件）是一个 Android 行情桌面小组件与自选管理应用，支持最多三只自选股票、实时搜索、本地缓存和定时刷新。

## 构建

Android Studio 打开此目录，使用内置 JDK 和 Android SDK 36。最低 Android 15（API 35）。命令行示例：

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

输出：`app/build/outputs/apk/debug/app-debug.apk`。安装后从桌面小组件列表添加 **行情小组件**。实机需核对：首次加载、增删与拖动、浅色/深色切换、手动刷新、断网缓存、息屏后自动刷新。半小时为非精确间隔，受系统省电策略影响。

## 调试入口

- 在 Android Studio 打开 `StockWidget/` 根目录，选择 `app` 运行配置，应用 ID 为 `com.example.stockwidget`。
- `app/src/main/java/com/example/stockwidget/`：`MainActivity.kt` 管理自选、搜索与颜色模式，`MyWidget.kt` 负责桌面展示和定时刷新，`SinaFinanceApi.kt` 请求并解析行情，`StockFormatting.kt` 处理名称、涨跌方向和时间显示，`StockPreferences.kt` 保存设置和缓存。
- 界面布局：`app/src/main/res/layout/activity_main.xml` 和 `widget_layout.xml`。测试：`app/src/test/java/com/example/stockwidget/`。
- 颜色模式：从未手动切换时跟随系统深浅色；操作主界面顶部开关后，以用户最后一次显式选择为准。
- 小组件以 2×2 为主场景：只显示 1–2 只股票时隐藏空行；全角名称规范化并自适应字号；外汇不重复显示代码；零涨跌使用中性灰色；刷新时间遵循手机设置的 12/24 小时制（12 小时制使用 AM/PM，24 小时制使用 HH:mm）；点击组件主体打开主界面，点击右上角按钮刷新。

## 功能说明

- 最多三条自选，支持沪深、港股和五种外汇搜索；默认自选为 `AAPL`、`NVDA`、`0700.HK`。
- 行情来自新浪财经接口，港股按最新成交价和昨收计算涨跌幅；行情提供方可能延迟或改变字段。
- 刷新时优先请求最新行情，失败或部分失败时使用本地缓存并在组件中提示状态。
- 支持桌面 2×2 小组件、手动刷新、点击打开主界面以及定时刷新。
- 自动刷新使用唤醒型非精确闹钟，并在每次刷新、系统更新、开机或重新打开 App 后自动安排下一次；若被系统“强行停止”，需重新打开 App 或重新添加小组件恢复。部分厂商系统建议在电池管理中允许后台活动并开启自启动。
