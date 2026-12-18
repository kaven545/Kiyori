# 工具箱原生天气应用与统一多源/AI 天气引擎（2026-12-18）

## 已核实的架构决策与边界

- **唯一状态所有者**：`com.kiyori.feature.toolbox.weather.data.WeatherRepository` 统一持有首页天气胶囊（`homeSummary`，冷启动读轻量快速缓存）、工具箱全屏应用 `kiyori.weather`（`WeatherAppScreen`）以及原生 AI 工具 `weather_service`（`StandardWeatherTools`）的状态、定位、缓存与数据源路由。
- **废弃与清理**：旧 `com.kiyori.app.ai.weather` 包（`KiyoriWeatherModels`、`KiyoriWeatherRepository`、`KiyoriWeatherSheets`）及首页 `onWeatherSearch` 跳浏览器搜天气链路已完整移除；配置与缓存启动时自动兼容迁移旧 `kiyori_home_weather` 数据。
- **多源路由与和风安全红线**：
  - 支持 `SMART_AUTO`（默认：配和风走和风，未配走 Open-Meteo Forecast+CAMS AQI，失败切 MET Norway 备源）、`FREE_ONLY`、`QWEATHER_ONLY`。
  - 和风凭据（`QWEATHER_API_HOST` / `QWEATHER_API_KEY` / `QWEATHER_DEFAULT_CITY`）唯一托管在 `EnvPreferences`，强制 `*.qweatherapi.com` 官方 HTTPS 主机白名单，Key 仅经 `X-QW-Api-Key` Header 发送并全链路脱敏。
  - 和风 v1 实测字段：`humidity` 与 `cloudCover` 及 `precipitation.probability` 为 `0..1` 小数（需兼容转百分数），`wind.speed` 默认 `m/s`，`visibility` 默认 `m`；严禁调用热带气旋、海洋与辐射照接口。
- **AI 工具统一**：`extensions/qweather.ts`/`.js`（默认启用，保留原 10 工具并新增 `status` / `manage_cities`）与 `extensions/daily_life.ts`/`.js`（`search_weather`）均委托原生 `weather_service`，共享新鲜缓存与代理，彻底消除百度抓取验证码问题。
- **视觉与合同**：纯 Compose Canvas 矢量天气插画与交互图表（24h 曲线/降水/风速/UV、2h 分钟降水、7–10 日相对温差条、AQI 色谱条、风向罗盘、日出日落弧线），严格遵守 `KiyoriAlertDialog` / `KiyoriOutlinedTextField` / `KiyoriUiShapes` 与 `rememberKiyoriReducedMotion()`。
