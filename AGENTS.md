# 科小喵纯原生 Android（Kotlin + Jetpack Compose）长期开发约束

主工程为纯原生 Android（Kotlin 2.x + Jetpack Compose + Material 3 + Hilt + Room + DataStore + MapLibre Native），采用精简双模块结构（`:core-scraper` 纯 Kotlin JVM 解析模块 + `:app` Android 主模块）。

## 最高原则：1:1 沿用老仓库已跑通思路（禁止凭空重写协议）
本项目是老版科小喵（已归档于 `legacy-capacitor` 分支）的**纯原生 Android 技术栈升级与 1:1 复刻迁移**，不是从零发明新协议。
- **网络与协议迁移铁律**：迁移每个模块前，必须先逐行查阅老仓库对应实现（`apps/web/src/android/api.ts`、`apps/web/src/android/lib/*.ts`、`apps/web/src/pages/*.tsx`、`apps/web/src/app.css`、`mobile/android/.../*.java`），**100% 沿用已跑通的 URL、域名（如教务与 i 科大统一默认 `-s.haust.edu.cn`）、Query/Form 参数、请求头（`Referer` / `User-Agent`）、60 秒自动续登冷却 + 手动刷新绕过、Cookie 域与解析规则**；禁止擅自增加老版不存在的强校验或猜测未验证的接口路径。
- **已锁定视觉与模块规范（5 Tab 架构）**：
  - 底栏固定为 5 Tab 纤细线性图标液态玻璃栏（`LiquidFloatingTabBar` / `kyant0:backdrop`）：**首页 / 学习通 / 资料 / 充电桩 / 我的**；
  - 首页（第 1 屏）已完成 1:1 视觉与交互对齐（双校区最新 GeoJSON + 跑道/球场标线 + 路牌 + 6 颗右侧圆钮 + 5 颗快捷胶囊原位展开 + 原生 `FastCodeDialog` 取件快码 + 真 GPS 定位 + 跟手上滑抽屉）；
  - **资料（河科汇资料库）预览选型**：列表/搜索/收藏/下载纯原生 Compose；**PDF 使用 Android 原生 `PdfRenderer` 高速渲染**，**DOCX 使用轻量局部 WebView（复用 mammoth）或一键调系统应用打开**；
  - **充电桩**：直接对接现网四平台充电桩接口（81 站 1,752 口）。
- **1:1 迁移自动化门禁（Roborazzi + Maestro）**：
  - 禁止一次性盲写多屏；按 **学习通 → 资料 → 充电桩 → 我的 → 首页上滑抽屉与真机终验** 逐屏推进；
  - 每完成 1 屏必须补充对应的 `Roborazzi` Compose 视觉+交互单测（`app/src/test/kotlin/.../ui/`）与 `.maestro/` YAML 交互契约，并运行：
    - `./gradlew :core-scraper:test :app:recordRoborazziDebug :app:assembleDebug`（使用 JDK 17/21）；
  - 必须目视核验 `Roborazzi` 输出的 PNG 截图（明/暗主题与核心交互态），确认无明显视觉/交互偏差后再进入下一屏；
  - 全部 5 屏在 JVM 视觉单测与模拟器 Maestro 契约通过后，在真机完成终验（120Hz 液态玻璃折射、流体云/超级岛、真实账号全链路、老版无感覆盖升级）。

## 核心工程约束
- **包名与升级兼容**：严格沿用 `applicationId = "cn.edu.haust.campusassistant"` 与老版正式签名证书（本地 `keystore.properties` 绝不入库）。`minSdk = 26`，`targetSdk = 36`，`versionCode >= 100`。
- **老版数据无感迁移契约**：
  - 教务记住密码：`AndroidKeyStore` Alias `haust.school-credentials.v1`，`SharedPreferences` `haust_school_credentials`（Key：`ciphertext`、`iv`，`AES/GCM/NoPadding`，Base64 `NO_WRAP`，JSON `{"username":"...","password":"..."}`）。
  - 学习通记住密码：优先 `haust_chaoxing_credentials_v2`（Alias `haust.chaoxing-credentials.v2`），回退 `haust_chaoxing_credentials`（Alias `haust.chaoxing-credentials.v1`）。
  - 推送排程、实况窗与隐藏最近任务配置严格兼容原 `SharedPreferences` 文件与键名。
- **凭据与状态隔离**：登录态、记住密码、业务缓存分开管理；切换身份须处理内存、持久化与在途请求。禁止硬编码凭据、提交会话、打印明文密码或上传未脱敏的 build/verify 产物。
- **数据可信度分级**：明确区分可信空数据、未接入、认证过期、网络/解析错误与旧缓存。测试数据仅用于隔离测试。
- **验证门禁**：
  - 解析修改必须运行 `:core-scraper:test`（且所有正则必须兼容 Android ICU 引擎，显式转义字面量 `\{` / `\}` / `\[` / `\]`）。
  - Android 改动需在 JDK 17/21 环境下运行 `:core-scraper:test :app:testDebugUnitTest :app:assembleDebug`。
  - 每项验收记录设备、Android 版本、构建变体与证据，区分离线单测、模拟器与真实账号对账。
