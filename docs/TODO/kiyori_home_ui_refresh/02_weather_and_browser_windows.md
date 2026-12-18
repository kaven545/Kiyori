# 2. 天气与浏览器窗口

状态：[DONE]

## 天气

- 已授权定位时首页自动刷新；未授权时只显示天气入口，点击后请求权限。
- 定位使用 Android/AndroidX 原生位置 API；城市使用 `Geocoder` 解析。
- 当前天气请求使用 Open-Meteo `current=temperature_2m,weather_code&timezone=auto`，默认摄氏度。
- 成功状态显示 WMO code 对应图标、整数温度与当前城市。
- 点击成功天气，以当前搜索引擎搜索“城市名 天气”并进入 Browser Home。
- 没有有效成功快照时，定位、城市解析或网络失败显示明确的可重试状态；不展示未经验证、过期或
  虚假的城市与温度。
- Open-Meteo 免费接口限非商业用途；坐标会发送给第三方服务，文档必须保留该隐私与许可边界。

### 2026-08-20 首显与稳定性优化

- 每次完整成功结果保存城市、摄氏温度、WMO 视觉类型和观测时间；冷启动读取仍在展示时限内的
  已验证快照并立即显示，同时继续实时刷新。
- 定位从启用 provider 的短时 last-known 位置中选择最新有效项；没有符合时限的位置时请求一次
  当前定位，并由明确超时取消。
- 取得位置后并行执行 `Geocoder` 城市解析与 Open-Meteo 请求，不再串行叠加两段等待。
- 当前已有有效天气时，刷新期间继续显示该天气；刷新失败结束刷新状态并记录错误，不把有效显示
  覆盖成失败图标。只有没有可显示快照时才进入可重试错误态。
- 损坏、未来时间、超过展示时限、空城市、非有限温度或未知视觉类型的快照全部拒绝。
- 快照只用于首显和刷新期间的当前 UI，不改变点击天气后的搜索 owner，也不增加天气详情页。
- 当前实现固定快照展示时限为 6 小时、last-known 定位时限为 30 分钟、当前定位超时为 8 秒；
  `KiyoriWeatherModelsTest` 已覆盖纯状态与校验策略，联合定向 JVM、Kotlin 编译、正式门禁、
  Debug APK 与静态产物审计均已通过；设备首显时延仍按联合计划验收。

### 2026-12-18 工具箱内置全屏天气应用与统一多源/AI 引擎重构

- 废弃旧版首页天气底部抽屉（`KiyoriWeatherSheets`）与跳浏览器搜天气路径（`onWeatherSearch`），重构为工具箱内置原生全屏应用 `kiyori.weather`（`com.kiyori.feature.toolbox.weather`）。
- 唯一状态所有者 `WeatherRepository` 统一驱动首页左上角天气胶囊（冷启动仅读轻量 `homeSummary` 快照，支持预警级别色点）、工具箱/负一屏/AI 抽屉全屏多城市 `WeatherAppScreen` 及原生 AI 工具 `weather_service`。
- 完整继承 4 级抗脆弱定位与 6 级逆地理城市解析，统一经 `applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)` 联网；内置双轨多源路由（智能优先 / 纯免费源 Open-Meteo Forecast+CAMS AQI + MET Norway Locationforecast 2.0 备源 / 仅和风天气 v1+v7）。
- 和风天气配置（`QWEATHER_API_HOST` 严格 `*.qweatherapi.com` HTTPS 白名单、`QWEATHER_API_KEY` 仅经 `X-QW-Api-Key` Header 发送且全链路脱敏、`QWEATHER_DEFAULT_CITY`）直接委托 `EnvPreferences` 原子读写，内置一键连通测试；严禁调用热带气旋、海洋与辐射照接口。
- 升级 `extensions/qweather.ts`/`.js`（默认启用，免 Key 走免费源、配 Key 无感升级和风，新增 `status` 与 `manage_cities`）及 `extensions/daily_life.ts`/`.js`（`search_weather` 直连 `weather_service` 消除百度验证码阻断）。
- 2026-12-18 验收证据：
  - JVM 单元测试 + 实网和风端到端测试：`WeatherEngineTest`（10/10 通过，含北京连通性及杭州实况/逐小时/多日/AQI/分钟降水/生活指数/日出日落）；
  - Compose Robolectric UI 测试：`WeatherUiRobolectricTest`（1/1 通过，覆盖主页/城市管理/设置子页切换）；
  - 目录与壳导航测试：`ToolboxCatalogTest`、`ToolboxInitialLayoutTest`、`KiyoriMusicNavigationTest`、`KiyoriDesignThemeTest` 全部通过；
  - 真机视觉排版、系统定位权限弹窗与高刷新率手势滑动现场：`verification_pending`。

## 窗口

- 首页显示共享 Browser Runtime 的真实窗口总数。
- 首页与浏览器底栏第四项共同使用 `WebSessionBrowserWindowCountIcon` 的方框数字视觉。
- 点击按钮打开 Browser Home，并令原 `WebSessionBrowserHost` 显示 `WebSessionBrowserSheetRoute.TABS`。
- 不创建首页专用标签列表、页面副本或第二个 WebView。

## 验收

- 创建、关闭浏览器窗口后首页计数同步。
- 首页窗口按钮和浏览器底栏第四项到达同一个窗口总览页面。
- 天气权限拒绝、定位失败和请求失败不会触发无关导航。
