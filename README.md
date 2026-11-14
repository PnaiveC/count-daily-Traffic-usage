# 每日流量

本地、离线、单页的 Android 每日流量明细工具。

当前状态：v0.3 已实现，可安装测试。功能：

- 选择今天或历史日期；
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

可安装 APK：[最新 Debug APK](https://github.com/PnaiveC/count-daily-Traffic-usage/releases/latest)

技术文档：

- [实现与交接说明](docs/02-implementation-handoff.md)
- [v0.3 迭代说明](docs/03-v0.3-implementation.md)

构建命令：

```powershell
.\gradlew.bat test
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```


本机验证：19 个 JVM 单元测试通过；lint、Debug/Release 构建成功；API 36.1
模拟器完成单日/范围查询、网络筛选、共享 UID 包名跳转、旋转恢复和深色模式验证。

实机验证：
1. 多台不同品牌的安卓设备实测不会崩溃、使用便捷。
2. 实测应用产生的数据以缓存形式存在，不会建立本地数据库。

当前 Debug APK 约 967 KiB，Release APK 约 62 KiB。

旧版长文档已移动到 `docs/archive/`，仅作历史参考，不再作为实现依据。
