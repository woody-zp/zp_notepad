# 黄杨工作台 · StocksLive

一个单仓库项目：**iOS 原生壳 + 行情/工作/待机 Web 前端**。

- iOS App：Swift + WKWebView，承载行情页面、健康/专注/日程、待机页。
- Web 前端：FastAPI + 原生 JS（无构建步骤），入口 `web/app.py`。
- CI：GitHub Actions 在每次 `main` 分支更新后自动构建**未签名 IPA**，产物在 Actions Artifact 中下载。
- 当前构建号从 **1** 重新开始；完整上线步骤见 [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md)。

> 仓库：<https://github.com/woody-zp/zp_notepad>。生产凭据、服务器地址等只放本地 `HANDOVER.md`，不入库。

## 目录

```
.
├── App/                     # iOS 原生壳、WebViewController、平台能力
├── Shared/  Widget/         # 共享代码与手表/小组件
├── web/                     # FastAPI 行情站点
│   ├── app.py               # 主入口
│   ├── static/              # 无构建 JS / CSS / 图片
│   ├── scripts/  tests/     # 数据任务与测试
├── tools/                   # 部署、页面走查、CSS 清理等脚本
├── project.yml              # XcodeGen 工程定义
├── build-ipa.sh             # 本地/CI 一条命令产出未签名 IPA
└── .github/workflows/       # GitHub Actions
```

## 版本交接（给下一位维护者 / AI）

> 只读本节即可定位绝大多数代码，避免通读全仓库。改动后请更新「版本记录」，并同步本文受影响的条目。

### 当前状态

| 项 | 值 |
| --- | --- |
| 版本 | `VERSION` = 0.0.11 |
| 最近同步提交 | `ebead48`（2026-12-06） |
| 运行形态 | 单进程 FastAPI；本地 `127.0.0.1:8099`，线上 uvicorn `127.0.0.1:8100 --workers 1`，nginx 反代 `/stocks/` |
| 运行数据 | `web/data/*.db`、`secret`、`auth.json`、`appkey`（不入库） |

### 架构一句话

`web/app.py` 一个 FastAPI 应用承载全部 API（约 174 条路由）+ 原生 JS 无构建前端（`web/static/`），SQLite 落库，nginx 反代，systemd 托管；iOS/Android 只是 WKWebView/WebView 壳。

### 后端代码地图（`web/*.py`）

| 文件 | 职责 |
| --- | --- |
| `app.py` | 主入口：全部路由、鉴权/多用户挂载、首页与静态资源版本注入、SSE |
| `store.py` | 业务 SQLite 存储层：持仓/关注、标签、笔记、报告、要闻、工作台、提醒 |
| `authmu.py` | 多用户身份层：users / sessions / 登录失败锁定 / 审计 |
| `quotes.py` / `quote_service.py` | 行情快照（腾讯）+ 统一读取层（TTL、stale、单飞刷新） |
| `market.py` / `marketdb.py` / `market_batch.py` | 市场行情、`market.db` 底座、夜间批处理 |
| `market_calendar.py` | 财经日程（财报、议息、期权到期、LPR 等） |
| `kline.py` / `trend.py` | K 线与全市场趋势选股 |
| `hot.py` / `heat.py` / `board.py` / `tags.py` | 热门板块/涨停、热度榜、板块选股、F10 标签 |
| `etf.py` / `chip.py` / `fundflow.py` / `company_profile.py` | ETF 持仓、筹码分布、资金流、公司介绍 |
| `livefeed.py` / `event_parse.py` / `brief.py` / `digest_tts.py` | 实时新闻、文本转日程、大盘分析、语音 TTS |
| `monitor.py` / `notify.py` / `qdi.py` / `weather.py` | 异动监控、截止提醒、场外基金盈亏、天气 |
| `wind.py` | Wind 数据接入（本地/特定环境才用） |
| `scan_kline_health.py` / `wincompat.py` | K 线健康巡检、跨平台文件锁 |
| `scripts/` | 数据任务：备份、摘要、趋势扫描、标记同步、多用户迁移等 |

### 前端代码地图（`web/static/`）

| 文件 | 职责 |
| --- | --- |
| `index.html` | 页面骨架，按固定顺序引入脚本 |
| `app-base.js` | 公共基础逻辑（最大文件）+ 通知/提醒进入缓冲 |
| `app-boot.js` | 启动心跳（页面不可见时跳过） |
| `app-chart.js` | K 线图与交互、历史拖动、当日涨跌说明 |
| `app-detail.js` | 个股/标的详情页 |
| `app-note.js` | 笔记 |
| `app-tag.js` | 标签与摘要语音预生成 |
| `app-trend.js` | 趋势榜、ETF 同名合并 |
| `app-work.js` | 工作台：任务/专注/班次 + 到点提醒（声/震/通知/全屏卡） |
| `app-standby.js` | 待机页、长按进入待机 |
| `style.css` / `style-hd.css` / `glass.css` | 主样式、高清样式、玻璃拟态视觉 |
| `glass.js` / `hd.js` | 玻璃效果与高清模式 |

> 静态资源版本：`app-*.js?v=` 与 `style.css?v=` 由服务端按文件内容哈希自动注入（见 `app.py` 约 4180–4235 行），**改代码不用手动 bump 版本号**。

### 数据表（SQLite）

- 业务库（`store.py`，通常 `data/stock.db`）：`stocks` `groups` `notes` `news` `news_digest` `news_read` `news_tomb` `reports` `report_sections` `report_reads` `digest_marks` `stock_flags` `stock_flag_tomb` `stock_live_news` `alerts` `alert_events` `tag_marks` `trash` `work_tasks` `work_types` `focus_modes` `focus_runs` `focus_steps` `focus_step_done` `shift_types` `shift_rosters` `shift_overrides` `meta`
- 行情库（`marketdb.py`，`data/market.db`）：`snap` `bars` `idx_snap` `cal_events` `runs`
- 多用户（`authmu.py`）：`users` / `sessions` / 审计

### API 约定

- 业务接口几乎都在 `app.py`，前缀 `/api/v1`；首页 `GET /`，下载 `GET /dl/{token}/{name}`。
- 资源分组（64 组）：`ai analysis assetver board boot bulk-delete calendar chip cover daily dashboard dca debug digest etf events feed flags fund fundflow funds global-markets global-search groups health heat hot hr keylevels kline live login logout lyric market me music news notes password perf price-alerts profile quote quotes rank release reports search session stocks stream tags token trash trend users watch weather wind work`。

### 关键约定 / 坑

- 生产必须 `--workers 1`：内存缓存 + SSE + SQLite 写，多进程会出问题。
- 鉴权在 `app.py` + `authmu.py`；`STOCK_COOKIE_PATH` 默认 `/stocks`，若改挂根路径需同步改。
- `web/data/` 是运行数据（权限 600/700），已被 `.gitignore` 排除，**不要提交**。
- 外部数据源（腾讯/东财/同花顺/新浪/财联社/open-meteo/Wind 等）各自封装在业务模块并带缓存，注意限流。
- 新增接口套路：`app.py` 加路由 → `store.py` 加读写 → 对应 `app-*.js` 调 `/api/v1/...` → 更新本节。

### 部署 / 同步（不含凭据）

- 服务器凭据、内网地址见本地 `HANDOVER.md`（已 git 排除，**勿提交**）。
- 更新流程：本地打包 `web/`（排除 `data/` 运行库与 `venv/`）→ scp 到服务器 → 解压到 `/www/wwwroot/stock-site` → `systemctl restart stock-site`；详细命令见 `HANDOVER.md`。
- 也可用 `tools/deploy2.py`（需 root 密码 SSH）。服务器：Debian 12 + Python 3.11 venv + nginx（`/etc/nginx/conf.d/stockslive.conf`）+ systemd `stock-site`。

### 版本记录

| 日期 | 版本/提交 | 变更摘要 |
| --- | --- | --- |
| 2026-12-06 | `0.0.11` / `ebead48` | 同步本地新功能：chart/work/standby 前端、`store.py`、`notify.py`、样式与首页；部署到服务器 |

> 每次发版请在此表追加一行，并更新「当前状态」。

## 部署手册

完整版：[`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md)，包含服务器 systemd/nginx/HTTPS、数据库备份、`deploy2.py`、GitHub Actions 与签名。

## IPA 自动构建

工作流：`.github/workflows/build-ipa.yml`

- 触发：推送到 `main`，或手动 `workflow_dispatch`
- Runner：`macos-15-intel`
- 步骤：安装 `xcodegen` → `./build-ipa.sh` → 上传 Artifact
- 产物：`StocksLive-unsigned-ipa` 中的 `StocksLive-unsigned.ipa`


本地构建：

```bash
brew install xcodegen
./build-ipa.sh
# 产物：build/StocksLive-unsigned.ipa
```

IPA 未签名，需用 Sideloadly / AltStore / 自己的证书重签后安装。

## 本地运行 Web

```bash
cd web
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
STOCK_SITE_PASSWORD=你的密码 uvicorn app:app --host 127.0.0.1 --port 8099
```

打开 `http://127.0.0.1:8099/`。首次启动会生成 `web/data/secret`、`auth.json`、`appkey`，这些文件已在 `.gitignore` 中排除。生产环境由 nginx 反代 `/stocks/`，服务监听 `127.0.0.1:8099`。

## 部署 Web

部署脚本只上传代码和静态资源，不覆盖线上数据库：

```bash
cp tools/deploy.env.example tools/deploy.env
# 编辑 tools/deploy.env，填入主机、账号、密码
source tools/deploy.env
python3 tools/deploy2.py check
python3 tools/deploy2.py static   # 仅前端，不重启
python3 tools/deploy2.py backend  # Python + 重启 + 健康检查
```

`tools/deploy.env` 已被忽略，不要把密码提交进仓库。

## 安全

- 不提交：`web/data/` 运行库与密钥、`tools/deploy.env`。
- 所有生产密码、App Key 都通过环境变量或 GitHub Secrets 注入。
- 仓库保持私有；如需公开，先确认代码中的第三方许可证与 MFi 合规边界。
