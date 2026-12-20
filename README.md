# StockWidget · 行情小组件

在 Android 桌面上用一个 **2×2 小组件**查看最多三项自选股票或汇率的最新价格、涨跌幅和更新时间。支持 Android 15（API 35）及以上版本。

![深色模式下的行情小组件，展示美团、腾讯控股和日元兑人民币汇率](app/src/main/res/drawable-nodpi/widget_preview.png)

## 快速上手

1. [构建并安装应用](#从源码构建)，长按桌面空白处，从小组件列表添加 **行情小组件**。
2. 点击小组件主体打开自选列表。首次使用时，列表中已有 `AAPL`、`NVDA` 和 `0700.HK`。先删除一项，即可搜索并添加新的自选。
3. 拖动自选右侧的手柄调整显示顺序。只保留一两项时，小组件会隐藏空行。
4. 点击小组件右上角的刷新按钮，立即请求最新行情。

应用和小组件默认跟随系统深浅色。手动切换应用顶部的「深色」开关后，会记住这次选择。更新时间按手机的 12 / 24 小时制显示。

## 可以搜索什么？

| 类型 | 搜索方式 |
| --- | --- |
| 沪深 A 股、港股 | 输入名称或代码，例如 `腾讯控股` 或 `600519` |
| 人民币汇率 | 输入 `汇率` 查看港币、日元、美元、欧元和英镑兑人民币的汇率，也可以输入 `日元` 或 `JPY` 等关键词 |

默认列表中的美股可以显示行情，但目前不支持美股搜索。删除后无法通过搜索重新添加。

## 刷新与缓存

- **自动刷新**：每次刷新后约 30 分钟再次请求行情。系统省电策略可能推迟执行，实际间隔并不固定。
- **网络异常**：未获取到新行情的条目会优先显示本地缓存。看到「部分更新」或「缓存」时，请注意部分价格可能不是最新值。
- **刷新停止**：如果曾在系统设置中强行停止应用，请重新打开应用或重新添加小组件。若仍无法自动刷新，请检查系统是否允许后台活动和自启动。

搜索和行情数据来自新浪财经，可能存在延迟或缺失，仅供参考。

## 从源码构建

安装 Android Studio 和 Android SDK Platform 36，然后克隆仓库：

```sh
git clone https://github.com/shino-996/StockWidget.git
cd StockWidget
```

用 Android Studio 打开项目根目录，等待 Gradle 同步完成，选择 `app` 运行到设备。也可以配置好 `JAVA_HOME` 和 `ANDROID_HOME` 后，在项目根目录构建调试包并运行单元测试：

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Windows 下使用 `gradlew.bat`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，连接设备后可执行 `./gradlew :app:installDebug` 安装。

## 代码导航

- [MainActivity.kt](app/src/main/java/com/example/stockwidget/MainActivity.kt)：搜索、自选管理和深色模式切换。
- [MyWidget.kt](app/src/main/java/com/example/stockwidget/MyWidget.kt)：小组件渲染、点击事件和刷新调度。
- [SinaFinanceApi.kt](app/src/main/java/com/example/stockwidget/SinaFinanceApi.kt)：搜索与行情请求、数据解析。
- [StockFormatting.kt](app/src/main/java/com/example/stockwidget/StockFormatting.kt) 和 [StockPreferences.kt](app/src/main/java/com/example/stockwidget/StockPreferences.kt)：显示格式、偏好设置与行情缓存。
- [界面布局](app/src/main/res/layout/) · [单元测试](app/src/test/java/com/example/stockwidget/)
