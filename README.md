# StockWidget · 行情小组件

在 Android 桌面上用一个 **2×2 小组件**查看最多三项自选股票或汇率的最新价格、涨跌幅和更新时间。支持 Android 15（API 35）及以上版本。

![深色模式下的行情小组件，展示美团、腾讯控股和日元兑人民币汇率](app/src/main/res/drawable-nodpi/widget_preview.png)

## 快速上手

1. [构建并安装应用](#从源码构建)，长按桌面空白处，从小组件列表添加 **行情小组件**。
2. 点击小组件主体打开自选列表。首次使用时，列表中已有 `AAPL`、`NVDA` 和 `0700.HK`。先删除一项，即可搜索并添加新的自选。
3. 拖动自选右侧的手柄调整显示顺序。只保留一两项时，小组件会隐藏空行。
4. 点击小组件右上角的刷新按钮，立即请求最新行情。

应用和小组件默认跟随系统深浅色。手动切换应用顶部的「深色」开关后，会记住这次选择。更新时间按手机的 12 / 24 小时制显示。

## 搜索指南

股票和外汇共用一个搜索框，无需切换市场。输入 `USD` 时，代码完全匹配的美股会排在美元相关汇率之前。

### 股票

输入股票名称或代码，代码不区分大小写。完全匹配的结果优先显示。

| 市场 | 名称示例 | 代码示例 |
| --- | --- | --- |
| 沪深 A 股 | `贵州茅台`、`平安银行` | `600519`、`000001` |
| 港股 | `腾讯控股` | `0700.HK` |
| 美股 | `苹果`、`英伟达`、`伯克希尔B` | `AAPL`、`NVDA`、`BRK.B` |

### 外汇

| 查询方式 | 输入示例 | 搜索结果 |
| --- | --- | --- |
| 浏览常用汇率 | `汇率`、`外汇` | 常用货币对列表 |
| 按币种查找 | `美元`、`JPY`、`离岸人民币` | 包含该币种的货币对 |
| 指定兑换方向 | `USD/JPY`、`USDJPY`、`美元兑日元` | 仅显示美元兑日元 |

`USD/JPY` 表示 1 美元可兑换多少日元，反向请搜 `JPY/USD`。两个方向分别查询，不用倒数估算。

常用货币对可离线搜索，其他组合需在线确认该方向有报价。更新行情需要网络。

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
- [MarketSearch.kt](app/src/main/java/com/example/stockwidget/MarketSearch.kt)：识别搜索词、匹配货币对、合并和排序结果。
- [SinaFinanceApi.kt](app/src/main/java/com/example/stockwidget/SinaFinanceApi.kt)：搜索与行情请求、数据解析。
- [StockFormatting.kt](app/src/main/java/com/example/stockwidget/StockFormatting.kt) 和 [StockPreferences.kt](app/src/main/java/com/example/stockwidget/StockPreferences.kt)：显示格式、偏好设置与行情缓存。
- [界面布局](app/src/main/res/layout/) · [单元测试](app/src/test/java/com/example/stockwidget/)
