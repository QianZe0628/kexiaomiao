# 科小喵长期开发约束
主工程为 React/TypeScript + Capacitor Android，Electron 与 Android 复用界面并各自提供数据适配。根目录之外的 HTML 原型仅作为视觉参考。接手开发前先阅读 `docs/PROJECT_CONTEXT.md` 和 `docs/ROADMAP.md`。
- 修改前沿 main.tsx → App.tsx → 数据门面 → 平台适配 → 原生插件追踪。保留桌面兼容和可用功能，优先局部修复。
- 登录态、记住密码、业务缓存分开管理；切换身份须处理内存、持久化、在途请求。禁止硬编码凭据、提交会话或上传未脱敏的 build/verify。
- 区分可信空数据、未接入、认证过期、网络/解析错误和旧缓存。测试数据只用于隔离测试。
- Web 改动先做类型检查。解析修改运行现有离线测试并覆盖实际 Android 入口。移动产物先构建 Web，再同步 Capacitor，最后按目标变体运行 Gradle。核对签名、版本、资源摘要。
- 每项验收记录设备、WebView、构建和证据。历史探针、桌面单测、模拟器和真实账号对账分别标记。审计任务只更新文档。
- 隐私与协作边界：教务/学习通/成绩/体测/校园卡/电费 100% 本地直连官方，零学校凭据上云、零错误日志自动上报；`charge.qianze.top` 仅传匿名设备凭证，`ugc.luoyangcampus.cn` 与官方 `catalog.json` 双目录解耦。涉及跨仓库改动 `campus-charge` 时遵循其仓库自身的 `AGENTS.md`。
- UI 与样式约束：浅/深色统一走 CSS 变量并兼容低版本 Android WebView（Chrome 80+）；并排弹窗按钮禁止复用全局 `.primary`（自带 `width:100%`），统一使用 `.sheet-actions` / `.sheet-btn-*` 与 `.sheet-seg-*`（勿复用页面私有样式如 `food-mode-switch`）。
- 发包、环境与公告红线：Windows PowerShell 5.1 使用 `;` 与 `$LASTEXITCODE`（禁用 `&&`/`||`）；发版须同步 `mobile/android/app/build.gradle`、`apps/web/src/android/api.ts`（`appVersion`）与 `update-manifest.json`，并核对固定正式签名 SHA-256；勿提交 `keystore.properties`、`docs/科小喵数据流向与隐私安全自查说明.pdf`、`docs/kaiyuan-3d-plan.md`、`scripts/kaiyuan*`，勿误动 `git stash@{0}`。对外更新公告默认不提赞助内容，除非用户明确要求。
