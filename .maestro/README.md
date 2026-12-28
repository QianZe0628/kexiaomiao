# 科小喵 1:1 迁移自动化验收闭环（Roborazzi + Maestro）

## 1. 视觉秒级离线自查（Roborazzi，无需模拟器/真机）
在项目根目录运行（使用 JDK 17/21）：
```powershell
# 生成最新 Compose 渲染截图（输出到 app/src/test/snapshots/images/）
.\gradlew.bat :app:recordRoborazziDebug --console=plain

# 校验视觉回归（对比已锁定的基准截图）
.\gradlew.bat :app:verifyRoborazziDebug --console=plain
```

## 2. 跨技术栈交互 1:1 契约（Maestro，支持 MuMu 模拟器或真机）
同一套 YAML 交互脚本同时跑在老版 `haust-app` 和新版 `kexiaomiao-android` 上，确保交互零偏差：
```powershell
# 对现网老版跑交互基线
maestro test -e APP_ID=cn.edu.haust.campusassistant .maestro/01_home_interactions.yaml

# 对原生预览版跑同一套交互契约
maestro test -e APP_ID=cn.edu.haust.campusassistant.preview .maestro/01_home_interactions.yaml
```
