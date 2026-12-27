# 科小喵 · AI 开发交接与项目上下文（Project Context）

> 更新时间：2026-12-23  
> 仓库路径：`d:\AppStore\任务\haust-app`（GitHub：`https://github.com/asweopqvcbmbko-cmyk/kexiaomiao`）  
> 当前分支与提交：`main` @ `76abb2c`  
> 最新正式发布：`v0.4.1`（`versionCode 47`，2026-12-22 发布）  
> Android 包名：`cn.edu.haust.campusassistant`  
> 固定正式签名证书 SHA-256：`639852e5e86ca7d81424f0e23872e4499657e26409b4bf9e90ee26c1c22ddeb0`  
> 本文档以当前源码、提交记录和已有审计文档为准，不包含任何账号密码、API Key、Token、免审口令或签名密钥。

---

## 1. 产品目标与核心定位

**科小喵**是面向河南科技大学（HAUST）学生的**开源、免费、无广告、端侧本地优先**的校园助手客户端，目标是在不中转或云端存储任何学生学校凭据的前提下，将日常高频校园能力（课表、考试、成绩/GPA、体测、空闲教室、通知、校园卡、空调/宿舍电费、充电桩、学习通、河科汇复习资料、离线 3D 校园地图、导师查询、食堂抽签、桌面小组件与系统级提醒）整合到一个流畅美观、兼顾浅/深色与鸿蒙卓易通/低版本 Android WebView 兼容的应用中。

### 平台覆盖
- **Android（主发布目标）**：React 19 + TypeScript + Tailwind CSS v4 + Capacitor 8（`minSdk 24` / `compileSdk 36` / `targetSdk 36`）。
- **Desktop（Electron 复用 UI）**：`apps/desktop`（Electron 33），与 Android 共用 `apps/web` 前端界面，各自提供数据适配层。修改前端时**必须保留桌面兼容**。
- **iOS（独立 SwiftUI 子工程）**：`apps/ios`（`CampusCharge.xcodeproj`），当前主维护重点仍在 Android 与共享 Web。
- **河科汇子工程**：`apps/hekehui`（公开资料与索引规范）+ `workers/hekehui-ugc-worker`（Cloudflare Worker UGC 投稿审核与电脑端网页上传门户）。

---

## 2. 全部功能清单与真实状态

状态标注口径：
- **已实现（已发布）**：已进入 `v0.4.1` 正式 APK 且有源码调用链。
- **已实现（待部署）**：代码已推 `main`，但外部服务尚未重新部署。
- **已实现（未完全验证）**：代码已落地且单测/构建通过，但仍缺完整真实账号/线上环境闭环证据。
- **已计划**：路线图确认方向，源码尚未实现。

| 模块 | 主要源码入口（相对 `apps/web/src` 或仓库根） | 状态 | 说明与边界 |
| --- | --- | --- | --- |
| 统一身份认证 / WebVPN 与无感续登 | `android/api.ts`、`android/lib/auth-flow.ts`、`SchoolBrowserPlugin.java`、`SchoolCredentialsPlugin.java` | 已实现（已发布） | `AndroidKeyStore` + `AES/GCM/NoPadding` 本机加密存凭据（可选）；含全局防锁号熔断、60 秒冷却、跨 `versionCode` 升级自愈与 `flushCookies` |
| 课程表（日/周视图 + 自定义编辑 + 日历/闹钟） | `pages/Schedule.tsx`、`components/ScheduleEditModal.tsx`、`lib/schedule-edits.ts`、`lib/calendar-export.ts`、`android/lib/calendar-sync.ts`、`CalendarSyncPlugin.java` | 已实现（已发布） | 支持 1–20 周选周、智能 5/7 列、实验课入表、单节覆写/隐藏/自定义个人日程（同步不覆盖）、系统日历直写、`.ics` 导出、一键唤起系统闹钟 |
| 考试安排与考前资料置顶 | `pages/Subs.tsx`、`lib/exam-resource-match.ts`、`components/ExamResourcePinSection.tsx`、`android/lib/native-push.ts` | 已实现（已发布） | 纯本地匹配教务考表 × 河科汇资料 × 学习通课程（零网络上传）；支持手动绑定/纠偏/隐藏；考前 7 天与 3 天 09:00 本地提醒 |
| 成绩与绩点 + 本学期期末推算 | `pages/GradesPage.tsx`、`lib/grades.ts`、`android/lib/eams.ts` | 已实现（已发布） | 本地直连教务历史成绩；内置河科大官方算法（必修 ×1.2、选修/公选 ×1.0，学位线 >2.5）；支持学期筛选、排除试算、手动改系数、从本学期课表自动带出未出分课程推算（字符串输入态已修前置 `0`）与「目标总 GPA 反推」；登出全链路清缓存 |
| 体质测试（WebVPN 同步 + 2014 国标估算 + 校园跑） | `pages/FitnessPage.tsx`、`lib/fitness-standard.ts`、`lib/grades.ts`、`android/api.ts` | 已实现（未完全验证） | 固定优先 `/Home/QueryScore` + `/Home/Index` 兜底，含表格/键值对/纯文本形态 D 解析、浏览器页内同源 `iframe` 自动抓取与记忆成绩页 URL；内置 2014 国标大一二/大三四男女生 7 项标准分 + 20 分附加分估算器、河科大校园跑加分（大一学期累计 / 大二至大四年度累计）、毕业体测测算、年度安排公告；**仅 1 次真机首页自动抓取成功记录，`/Home/QueryScore` 完整多学年表待更多样本复核** |
| 校园通知（全校 + 教务 + 30 学院） | `android/lib/notices.ts`、`pages/Subs.tsx`、`components/CollegePickerModal.tsx` | 已实现（已发布） | 原生 HTTP 并发直连 + WebVPN 自动通道；支持 VSB 与 `info/*.htm` 静态路径、正文图片原生代理防裂图与灯箱缩放、v4 缓存自愈（保留已读记录） |
| 空闲教室查询 | `pages/Classrooms.tsx`、`android/lib/classrooms.ts` | 已实现（已发布） | 开元/西苑双校区、教学楼、今/明/后天、多节次组合筛选，与 3D 校园地图双向联动定位 |
| 校园卡余额 | `android/lib/card.ts`、`pages/Subs.tsx` | 已实现（未完全验证） | 只读我i科大首页余额；真机偶发 `校园卡页面未返回有效余额 (hasCard=true,dashYuan=true,len=418)` 需跟进 |
| 宿舍空调电费 & 照明电费 | `android/lib/aircon-electricity.ts`、`android/lib/dorm-electricity.ts`、`components/DormBinding.tsx`、`components/DormElecBinding.tsx` | 已实现（已发布） | 空调走完美校园（`h5cloud.17wanxiao.com`）；照明电走统一支付平台（`cwpay.haust.edu.cn`）；首页合为双表切换卡片；切出「常用」到「工具」后点击打开双表弹窗 |
| 超星学习通 | `android/lib/chaoxing.ts`、`android/lib/chaoxing-auth.ts`、`pages/Dashboard.tsx` | 已实现（已发布） | 待办/资料/进度三栏、2 路小并发 HTTP + 10 分钟 SWR 缓存、手势左滑忽略旧课、手动勾选完成、考试安全模式、课件直下 `Download/科小喵/<课程名>/`（按用户决策：课件入口保留在学习通底栏，不再塞进课程详情弹窗） |
| 离线 3D 校园地图（开元 + 西苑） | `components/KaiyuanMap.tsx`、`components/campus-3d-style.ts`、`components/kaiyuan-3d-models.ts`、`components/xiyuan-3d-models.ts`、`pages/Home.tsx` | 已实现（已发布） | MapLibre GL 纯离线渲染，零 API Key；开元/西苑双校区精细建模、昼夜双色光照、建筑贴士、GPS 实时定位（仅本地计算）、一键唤起高德/百度导航；右下角 POI 快捷胶囊默认收起 |
| 首页上滑双页自定义卡片抽屉 | `pages/Home.tsx`、`app.css` | 已实现（已发布） | 悬浮液态水滴切换器（`常用 ⇄ 工具`），14 个模块（`focus`/`exam`/`notices`/`schedule`/`power`/`chargers`/`card`/`food`/`classrooms`/`mentors`/`hekehui`/`guide`/`grades`/`fitness`）支持长按互换（`haust.ui.homePinnedCards.v2` 自动迁移 `v1`）、高信息密度大卡片、会话级返回位置记忆、全局禁误触长按复制 |
| 四平台聚合充电桩 & 灵动岛 | `pages/ChargersPage.tsx`、`components/ChargeContent.tsx`、`android/lib/charge-*.ts`、`ChargeLiveIsland*.java`、`ChargeNotifyWorker.java` | 已实现（已发布） | 聚合四平台实时空闲数据、分校区筛选（开元/西苑/全校）、跨校区收藏、后台空闲提醒、Android 16 超级岛/灵动岛实况胶囊；外部读节点负载均衡 |
| 河科汇原生资料库 & UGC 投稿（PR #21） | `components/HekehuiHub.tsx`、`components/HekehuiUgcModal.tsx`、`lib/hekehui.ts`、`apps/hekehui`、`workers/hekehui-ugc-worker/src/index.ts` | 已实现（已发布） | 9 大学科 300+ 份资料、在线 PDF/DOCX 预览（`DOMParser` 白名单消毒防 XSS）、双目录合并（`catalog.json` + `ugc-catalog.json`）、AI 初审/免审口令直传、贡献者署名、举报熔断；**注意**：`HekehuiHub` 内仍保留独立手动 `gpa` Tab，与教务联动 `GradesPage` 并存 |
| 河科汇电脑端网页上传门户 | `workers/hekehui-ugc-worker/src/upload-page.ts`、`workers/hekehui-ugc-worker/src/index.ts`（`GET /`、`/upload`） | 已实现（待部署） | 提交 `76abb2c` 已推送 `main` 且单测 5/5 通过；**待 Worker 维护者在 `workers/hekehui-ugc-worker/` 执行 `npx wrangler deploy` 上线 `https://ugc.luoyangcampus.cn/`** |
| 今天吃什么（美食抽签 + 云端投稿） | `pages/FoodPickerPage.tsx`、`lib/food-catalog.ts`、`components/food-picker.css` | 已实现（已发布） | 转盘/列表双模式、校内食堂/校外/外卖/饮品等分层分类、收藏/屏蔽、大图灯箱预览、自定义上传卡片、直连 `charge.qianze.top/api/v1/food-catalog`（当前线上 129 条） |
| 导师查询 | `pages/MentorsPage.tsx` | 已实现（已发布） | 收录 21 学院 1181 位博导/硕导公开信息，离线秒搜、职称/学院筛选、收藏、复制邮箱、官网直达（按需懒加载） |
| 取件快码 | `components/FastCodeModal.tsx` | 已实现（已发布） | 零短信权限，快捷亮出淘宝/菜鸟、拼多多等平台身份码及跳转待收货页 |
| 原生推送与桌面小组件 | `components/PushSettingsView.tsx`、`components/WidgetSettingsView.tsx`、`NativePush*.java`、`*WidgetProvider.java`、`LiveCourse*.java`、`CourseQuietController.java` | 已实现（已发布） | 课前提醒、上课实况胶囊、上课自动勿扰、考试倒计时、低电费提醒、每日 12:00 通知汇总（默认关闭）；3 款矢量桌面小组件（今日 4×2 / 整周 4×4 / 状态 2×2）支持深色模式与透明度调节 |
| 新手引导 OOBE、更新器与赞赏致谢 | `components/Onboarding*.tsx`、`components/ImmersiveUpdateView.tsx`、`components/UpdateModal.tsx`、`components/SponsorBoard.tsx`、`components/ContributorSupport.tsx`、`AppUpdaterPlugin.java` | 已实现（已发布） | 液态玻璃分页引导 + 隐私声明 + 视觉模式 + 权限授权 + 烟花完成动效；GitHub Releases + 镜像代理拉取 `update-manifest.json`；三作者独立赞赏弹窗与云端赞赏致谢榜 |
| 诊断报告脱敏与匿名使用统计 | `lib/diagnostics.ts`、`lib/dau.ts` | 已实现（已发布） | 本地环形日志自动抹除学号/手机号/邮箱/JWT/Cookie/Token/URL 参数，**绝不自动上传**；Umami Cloud（`cloud.umami.is`）仅上报白名单页面路径/版本号/屏幕尺寸且支持一键关闭 |
| 全局 AI 助手（BYOK） | — | 已计划 | 仅存在于 `docs/ROADMAP.md`，源码尚未实现 |
| 统一离线书架（跨来源 PDF 归档） | — | 已计划 | 仅存在于 `docs/ROADMAP.md`，当前学习通课件与河科汇下载为独立目录 |

---

## 3. 技术架构与核心数据流

### 3.1 仓库与关联项目拓扑
```text
d:\AppStore\任务\haust-app/        # 主 monorepo（GitHub: asweopqvcbmbko-cmyk/kexiaomiao）
├── apps/web/                      # React 19 + TS + Tailwind v4 + MapLibre GL + Three.js 共享前端
│   ├── src/main.tsx               # 入口（按运行环境注入 Android/Electron 适配器）
│   ├── src/App.tsx                # 根状态机、导航、登出/切号清理、弹窗调度
│   ├── src/api.ts                 # 平台无关数据门面（window.haust 封装与安全降级）
│   ├── src/android/api.ts         # Android 全功能适配器（engine 队列、会话隔离、业务聚合）
│   ├── src/android/lib/           # 教务/学习通/通知/充电/电费/空教室/推送/小组件模块
│   ├── src/lib/                   # 跨平台纯逻辑（GPA/成绩、国标体测、河科汇匹配、美食、脱敏、DAU）
│   ├── src/pages/                 # 页面视图
│   ├── src/components/            # 弹窗、地图、液态玻璃、河科汇、引导等组件
│   └── tests/                     # 离线单测（JS + Node 24 --experimental-strip-types TS）
├── apps/desktop/                  # Electron 33 桌面端（复用 apps/web/dist）
├── apps/ios/                      # SwiftUI 独立 iOS 工程
├── apps/hekehui/                  # 河科汇公开站点与 catalog 校验脚本
├── workers/hekehui-ugc-worker/    # Cloudflare Worker（R2 隔离区 + AI 初审 + / 与 /upload 上传页）
├── mobile/android/                # Capacitor 8 Android 工程与 25 个 Java 原生插件/服务/小组件
├── docs/                          # 项目文档与审计说明
└── update-manifest.json           # 客户端在线检查更新清单（stable/beta + changelog）

关联外部仓库（独立目录，勿混淆）：
d:\AppStore\任务\campus-charge/    # GitHub: QianZe0628/campus-charge（Go 后端 + Vue 管理台）
                                   # 线上域名：https://charge.qianze.top（充电桩 + 美食目录/投稿 + 赞赏榜）
                                   # 本地目前停在 feat/admin-food-photos（PR #71 已 MERGED，改前先切 main && pull）
```

### 3.2 调用链与引擎调度
1. **启动与数据流**：`main.tsx` → 注入 `androidApi` / Electron preload 到 `window.haust` → `App.tsx` 回填本地快照 → `data.*` 门面 → `android/api.ts`（通过 `withEngine` 优先级队列串行管理隐藏 WebView，`high` 前台任务优先于 `low` 后台预热）→ 原生插件（`SchoolBrowserPlugin`、`SchoolCredentialsPlugin`、`DeviceAuthPlugin`、`AppUpdaterPlugin`、`NativePushPlugin`、`CalendarSyncPlugin`、`CampusLiveIslandPlugin`、`CampusWidgetPlugin` 等）。
2. **会话与身份隔离**：登录态、记住密码（`AndroidKeyStore` AES-GCM）、业务缓存严格分离；`noticeSessionVersion` 与 `changeSchoolSession()` 拦截切号前在途请求回写；登出/切号必须在全部 6 处重置点同步清空 `gradesData`、`fitnessData`、`clearCachedFitness()`（含 `haust:fitness:lastUrl`）、`courses`、`exams`、`card`、`aircon.jwt`、`aircon.session.v1`、教务/学习通/体测域名 Cookie。
3. **三类外部域名边界（详见 [SECURITY_AND_PRIVACY_AUDIT.md](file:///d:/AppStore/任务/haust-app/docs/SECURITY_AND_PRIVACY_AUDIT.md)）**：
   - **校方与官方平台（端侧直连，零中转）**：`cas/vpn/jwgl/i/cwpay/idle-classroom/tzcs/www/jwc/*.haust.edu.cn`、`*.chaoxing.com`、`h5cloud.17wanxiao.com`。
   - **非校方公开/协作服务（零学号/密码/Cookie）**：`charge.qianze.top`（含 `charge-read-{1101,1160,1307,9028}.qianze.top`）、`files.luoyangcampus.cn`、`ugc.luoyangcampus.cn`、`github.com` 与镜像代理。
   - **统计透明度说明**：**零错误日志自动上报、零行为轨迹遥测**；但存在 **Umami Cloud（`cloud.umami.is`）匿名 DAU/功能计数**（受「我的 → 关于应用 → 隐私许可 → 匿名使用统计」开关控制，关闭后零请求）以及充电桩后端的随机匿名设备心跳。对外沟通时必须准确表述这一点，不要混淆。

---

## 4. 用户 UI 审美、交互偏好与必须保留的设计

1. **视觉风格**：克制靛蓝主色（`--ik-iris`）+ 轻柔卡片（圆角 16–22px）+ 通透液态玻璃（悬浮底栏、分段滑块、顶部胶囊）；保留「液态折射 / 轻量流畅」双模式切换，兼顾低配机与省电。
2. **浅色/深色与卓易通兼容**：所有新页面/卡片必须使用 CSS 变量（`--ik-ink`、`--ik-slate`、`--ik-card`、`--ik-ground`、`--line`），深色模式下不可出现刺眼白块或白光晕；兼容 Android Chrome 80+ 旧版 WebView，避免无兜底的高版本 JS/CSS 语法。
3. **首页与底栏交互**：
   - 五栏悬浮底栏：`首页 / 学习通 / 资料 / 充电桩 / 我的`。
   - 首页地图右下角快捷胶囊**默认收起**为极简圆形箭头按钮（去掉无意义的充电桩数量角标），展开动画纯 GPU `transform: translate3d` + `opacity`。
   - 首页上滑抽屉必须保留**真正悬浮、无灰色底带遮罩的液态水滴切换器（`常用 ⇄ 工具`）**、左右独立滚动面板、14 模块长按互换自定义、高信息密度大卡片、以及二级页返回后停留在原抽屉页的会话连续性。
   - 全局 `user-select: none; -webkit-touch-callout: none`（仅表单/代码/`.selectable` 豁免），防止 MIUI/Android 长按图标误弹系统传送门或复制菜单。
4. **弹窗与表单规范**：
   - **禁止**在并排弹窗按钮上使用全局 `.primary`（它自带 `width: 100%; margin-top: 20px; display: block;`）；统一使用 `.sheet-actions` + `.sheet-btn-*`、`.sheet-form`、`.sheet-seg-2`/`.sheet-seg-3`/`.sheet-seg-7`、`.sheet-upload-card`。
   - 输入框支持自由删空与编辑，避免受控数字输入导致删空立刻回填前置 `0`。
5. **交互克制与归属感**：
   - 课程详情弹窗不堆砌学习通课件下载入口（课件下载保留在学习通底栏）。
   - 合作者赞赏码放在对应模块顶栏轻量胶囊及「我的 → 支持开发者」中，清晰展示各自署名。
   - **对外发包公告与群通知默认不提赞助内容**，除非用户明确要求。
6. **沟通与协作习惯**：用户常用 `/grill-me` 希望先查清代码再一次一问确认关键设计决策；回答偏好简洁中文，改完优先验证并通过正式签名 APK 装机验收。

---

## 5. 重要历史决策、理由与已踩坑/失败方案

| 决策 / 踩坑 | 原因 / 教训 | 最终采用方案 |
| --- | --- | --- |
| UI 从实验改版回退至 `v0.3.9` 基线 | 新 UI PR 改动面过大且引入深色模式/交互回退 | 保留 `v0.3.9` 视觉体系，只把「导师查询」等增量能力接进首页上滑菜单 |
| 纯离线 MapLibre GL 3D 校园地图 | 在线地图需要 API Key、耗流量、配色难统一 | 内置开元 + 西苑精细 3D GeoJSON/模型，像素比收敛至 1.5×，高德/百度仅作点击后外跳导航 |
| 河科汇双目录解耦 | 官方目录（GitHub Actions）与学生投稿若写同一文件会互相覆盖 | 官方只写 `catalog.json`，Worker 只读写 `ugc-catalog.json`，客户端启动自动合并并支持举报隔离 |
| 河科大 GPA 官方公式 | 最初误按普通 5.0 算，与河科大贴吧/官方口径不符 | `<60→0`，`≥60→(score-50)/10`；`学分绩点 = 学分 × 绩点 × 系数`（必修 `×1.2`，选修/公选 `×1.0`）；`GPA = ∑学分绩点 / ∑学分`（学位线 `>2.5`）；浮点舍入加 `+1e-9` 防 `2.962 ≠ 2.963` |
| 体测 `tzcs.haust.edu.cn` 同步 | 校外直连 HTTPS 不通；登录后首页无 `<table>`（`tables=0`），最初猜 5 个 URL 全部失败 | 走 WebVPN 域名 `tzcs-haust-edu-cn-s.haust.edu.cn`，固定优先 `/Home/QueryScore` + `/Home/Index`；新增形态 D 非表格纯文本兜底 + 浏览器页内同源 `iframe` 自动抓取并记忆路径 |
| 美食目录导入 `Error 1406` 与只剩 2 家 | MySQL `taste` 为 `VARCHAR(64)` 容不下最长 256 字描述；远端全量覆盖策略下仅 1 条 UGC + 1 条本地重复 | `campus-charge` PR #70 加宽列长度 + `truncateRunes` 保护并成功导入 128 条（现共 129 条）；前端 `mergeFoodCatalog` 增加 `name + area` 去重并规范 `/api/...` 图片域名 |
| `campus-charge` 管理台图片 404 | 管理台未打包静态 `food-photos/` 且未按 `BASE_URL=/admin/` 拼接 | PR #71 打包 40 张 WebP（1.46MB）并修复 `FoodHub.vue` 路径与分类筛选（已合并） |
| `food-mode-switch` / `.primary` 样式踩坑 | `GradesPage` 与 `FitnessPage` 误用仅在美食页加载的 `food-mode-switch`，导致切换栏退化成纯文字；全局 `.primary` 破坏并排弹窗按钮 | 统一使用全局 `.sheet-seg-2` / `.sheet-seg-3` / `.sheet-actions` / `.sheet-btn-*` |
| 期末推算输入框删不掉 `0` | `value={item.score}` 且 `onChange` 写 `Number(v) || 0` | 改为独立字符串态 `creditsText` / `scoreText` |
| Node 24 ESM 单测报错与 `engine.eval` 不存在 | TS strip-types 要求显式 `.ts` 扩展名；隐藏引擎接口名为 `engine.run` | `eams.ts` 显式引入 `../../lib/grades.ts`；调用处统一用 `engine.run` |

---

## 6. 当前版本、已知 Bug 与待办优先级

### 当前版本
- **已发布**：`v0.4.1`（`versionCode 47`），Commit `a39ef7e`（manifest 补 PR #21 说明于 `c6ce28c`），APK `12,150,203` 字节，SHA-256 `b9fec1992a3846ed1a03672fdfbb0a6496c1116e5d023fa32e9f041f49fd81cc`。
- **已推 `main` 未发新 APK**：`76abb2c`（`workers/hekehui-ugc-worker` 新增电脑端网页上传门户 `/` 与 `/upload`）。

### 已知 Bug 与待跟进清单
- **P0 · 部署收尾**：让有 Cloudflare 部署权限的维护者在 `workers/hekehui-ugc-worker/` 执行 `npx wrangler deploy`，使 `https://ugc.luoyangcampus.cn/` 电脑端上传页正式上线，并实测一次完整拖拽上传。
- **P1 · UI Bug（截图已确认）**：手机端 `apps/web/src/components/HekehuiUgcModal.tsx`（第 529–564 行）底部 `.hk-ugc-actions` 使用了全局 `.primary` + `.softbtn`，在窄屏深色下两个按钮被撑成大椭圆且文字断行（「上传并自动初 / 审」）。改用 `.sheet-actions` + `.sheet-btn-primary` / `.sheet-btn-cancel` 即可根治。
- **P1 · 线上核验**：检查 `campus-charge` PR #71 合并后 `https://charge.qianze.top/admin/` 的美食图片预览与分类筛选是否已自动部署生效；本地 `d:\AppStore\任务\campus-charge` 改前先切回 `main && git pull`。
- **P1 · 间歇性 Bug（日志已确认）**：真机 2026-12-22 20:25:29 出现 `[ERR] [card] refresh failed | Error: 校园卡页面未返回有效余额 (hasCard=true,dashYuan=true,len=418)`，需复现并优化 `android/lib/card.ts` 余额解析或重试时机。
- **P1 · 真机样本复核**：体测 `/Home/QueryScore` 多次一键同步、多学年/多单项数据解析需更多真实账号复核；教务成绩与河科大 GPA（含辅修/重修/缓考/等级制成绩）需持续对账。
- **P2 · 重复入口与代码整理**：`HekehuiHub.tsx` 仍保留独立手动 `gpa` Tab，可评估是否引导跳转新 `GradesPage`；`apps/web/src/android/lib/parse.ts` 与 `apps/desktop` 解析逻辑存在跨平台漂移风险。
- **P2 · 安全/隐私可选整改**：若学校信息中心提出进一步规范，按 `SECURITY_AND_PRIVACY_AUDIT.md` 第七节随时调整/下线离线导师名录、本机自动填充或 Umami 统计。

---

## 7. 本地构建、测试、签名与发布流程（Windows PowerShell 5.1）

> PowerShell 5.1 **不支持** `&&` / `||`，请用 `;` 并检查 `$LASTEXITCODE`。

### 7.1 类型检查与离线单测
```powershell
cd d:\AppStore\任务\haust-app\apps\web
npx tsc --noEmit
if ($LASTEXITCODE -eq 0) { npm test }
```
说明：`npm test` 依次运行 `offline-unit-test.mjs`（68 项断言）、`charge-backend-test.mjs`、`charge-stage2-test.mjs`、`charge-track-test.mjs` 及 6 组 Node 24 TS 单测（含 `exam-resource-match`、`exam-push-resource`、`ugc-worker-logic`、`schedule-edits`、`calendar-export`、`grades`）。

### 7.2 Web 构建 → Capacitor 同步 → Release APK → 签名核验 → 装机
```powershell
$env:JAVA_HOME = "D:\AppStore\android-tools\jdk"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

cd d:\AppStore\任务\haust-app\apps\web
npm run build
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

cd d:\AppStore\任务\haust-app\mobile
npx cap sync android
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

cd d:\AppStore\任务\haust-app\mobile\android
.\gradlew.bat assembleRelease
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$apk = "d:\AppStore\任务\haust-app\mobile\android\app\build\outputs\apk\release\app-release.apk"
$signer = (Get-ChildItem "D:\AppStore\android-tools\sdk\build-tools\*\lib\apksigner.jar" | Sort-Object FullName -Descending | Select-Object -First 1).FullName
& java -jar $signer verify --print-certs $apk
Get-FileHash $apk -Algorithm SHA256
& "D:\AppStore\android-tools\sdk\platform-tools\adb.exe" install -r $apk
```
- 正式证书 SHA-256 必须严格等于 `639852e5e86ca7d81424f0e23872e4499657e26409b4bf9e90ee26c1c22ddeb0`（确保老用户可无缝覆盖升级）。
- `keystore.properties` 仅存在本机，绝不提交、打印或上传。

### 7.3 正式发版 Checklist
1. 同步递增版本号：`mobile/android/app/build.gradle`（`versionCode` + `versionName`）、`apps/web/src/android/api.ts`（`appVersion`）。
2. 构建并核验 `kexiaomiao-v<ver>.apk` 签名 SHA-256、文件字节数与 APK SHA-256。
3. 更新根目录 `update-manifest.json`（`updatedAt`、`stable` 与 `changelog` 数组，注意同步镜像代理链接）。
4. 仅 stage 业务相关文件（**禁止**提交 `docs/科小喵数据流向与隐私安全自查说明.pdf`、`docs/kaiyuan-3d-plan.md`、`scripts/kaiyuan*`），commit 并 push 到 `origin/main`。
5. 使用 `gh release create v<ver> <apk> --notes-file <file>` 发布 GitHub Release（公告不提赞助，除非用户要求）。

### 7.4 本地保留文件（勿误删、勿提交）
- `docs/科小喵数据流向与隐私安全自查说明.pdf`
- `docs/kaiyuan-3d-plan.md`
- `scripts/kaiyuan*`
- `git stash@{0}`（`wip-5tab-heke-fastcode-before-pr3`）
- 外部无关目录：`D:\AppStore\任务\qq-bug-desk`、`d:\AppStore\任务\kexiaomiao-android`

---

## 8. 协作者模块分工与安全边界

| 协作者（署名 / GitHub） | 负责模块 | 维护与安全边界 |
| --- | --- | --- |
| **诗云**（`asweopqvcbmbko-cmyk`） | 科小喵主应用架构、教务/成绩/体测/电费/空教室/通知/学习通、开元 3D 地图、推送与灵动岛、桌面小组件、发版签名与合规审计 | 掌握正式 Android 签名密钥（仅本机）；负责 PR 审查与 Release 发布；遵守零云端学校凭据红线 |
| **未名**（`yanm50408-ctrl`） | 河科汇资料库（`apps/hekehui`）、在线文档预览、PR #21 UGC 自动审核与考前资料匹配、`workers/hekehui-ugc-worker` 部署、西苑 3D 建模 | `catalog.json` 与 `ugc-catalog.json` 双目录解耦；Worker 严控文件格式魔数、`pending/` 隔离、免审口令与举报熔断；考前匹配 100% 本地执行，绝不回传课表/考表 |
| **谴责**（`QianZe0628`） | `campus-charge`（Go 后端 + Vue 管理台）、四平台聚合充电桩、空口提醒、充电灵动岛、美食目录与投稿审核后台、云端赞赏致谢榜 | 仅接收本机随机匿名设备 ID（`X-Visitor-Id` / 设备令牌）；**严禁**携带学号/姓名/学校 Cookie；改动 `campus-charge` 须遵循其仓库 `AGENTS.md`（仅用 design tokens、不动采集器 connector ID 与 `sessions.json` 逻辑） |
| **共同安全红线** | 全体模块 | 不提交任何密钥/凭据/免审口令/未脱敏构建日志；遵守 `android:allowBackup="false"` 与最小权限原则；如网信办提出合规调整意见，第一时间配合下线或整改对应边界功能 |
