# 每日流量

本地、离线、单页的 Android 每日流量明细工具。

当前状态：v0.4 已在本地构建，待真机验收。功能：

- 快捷查询今天、昨天、近 7 天、近 15 天，也可选择单日或编辑起止日期；
- 最近 3 小时按刷新时刻向前滚动，可跨天，系统汇总为估算值；
- 查看设备、应用和共享 UID 的下载与上传量；
- 选择最多 15 天的日期范围，按天顺序读取并显示进度；
- 查看当天全部网络、移动数据或 Wi-Fi 的设备总流量；
- 查看按应用/UID 汇总的当天或范围内用量，按当前网络筛选降序排列；
- 共享 UID 统一放在底部“其它”，可展开 UID 组、包名和七日趋势；
- 点击应用按需展开最近 7 日用量；
- 点击应用图标或共享 UID 包名可打开系统应用信息；
- 跟随系统自动切换深色/浅色模式；
- 旋转屏幕或返回应用后保留展开项与七日趋势缓存；
- 内置帮助弹窗解释统计口径与限制；
- 系统保留多久就查询多久，不建立本地历史数据库。

已发布版本（可能早于本地开发版）：[最新 Debug APK](https://github.com/PnaiveC/count-daily-Traffic-usage/releases/latest)

技术文档：

- [v0.4 规划与验收](docs/04-v0.4-implementation.md) · [v0.3 交接](docs/03-v0.3-implementation.md)
- [v0.3 迭代说明](docs/03-v0.3-implementation.md)

构建命令：

```powershell
.\gradlew.bat test
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```


以下为 v0.3 验收记录。

本机验证：19 个 JVM 单元测试通过；lint、Debug/Release 构建成功；API 36.1
模拟器完成单日/范围查询、网络筛选、共享 UID 包名跳转、旋转恢复和深色模式验证。

实机验证：
1. 多台不同品牌的安卓设备实测不会崩溃、使用便捷。
2. 实测应用产生的数据以缓存形式存在，不会建立本地数据库。

v0.3 Debug APK 约 967 KiB，Release APK 约 62 KiB。

Release 使用用户目录下的 `Documents/Sign Cipher/DailyTraffic`（别名 `key0`）。在 Git 忽略的根目录 `local.properties` 设置 `dailyTraffic.storePassword`，私钥密码不同时另设 `dailyTraffic.keyPassword`。Debug 仍使用调试签名。

旧版长文档已移动到 `docs/archive/`，仅作历史参考，不再作为实现依据。
