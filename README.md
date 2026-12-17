# maimai library · 舞萌 DX 离线曲库 & 查分工具

基于纯原生 Android 框架（Java + Android SDK 34，无 AndroidX / Gradle 依赖）构建的舞萌 DX 离线曲库与查分工具。

## 主要功能

- **离线曲库与多维检索**：内置歌曲、谱面、别名与封面图，支持歌名 / 别名 / 在线别名 / 假名读音 / 曲师 / 谱师 / 歌曲 ID 检索，及分类、版本、谱面类型、标签、定数多维度筛选。
- **舞萌 DX 查分器与 Best 50**：支持 **水鱼查分器（Diving-Fish）**、**落雪查分器（LXNS）** 个人 API 与 **微信本地 VPN 传分**，支持多套本地与 Union 云端 Best 50 模板出图及自由缩放保存。
- **进度追踪**：按定数（`LevelCheck`）与版本牌子（`VersionCheck`）展示完成度，支持一键导出进度图。
- **新歌更新日历与附近机厅**：接入 LXNS 更新日历及 ReiUnion 附近/城市机厅查询。
- **数据源管理与更新**：支持定时检查更新 `dxdata` 与 MaimaiData 同源定数表，支持本地数据备份/恢复、多种动态背景性能模式与 GitHub Release 检查更新。

## 构建说明（Windows）

无需 Android Studio / Gradle，可直接通过本目录下脚本使用 JDK 17 与 Android SDK Build-Tools 34 手动打包：

```powershell
python download_tools.py
powershell -ExecutionPolicy Bypass -File setup_sdk.ps1
python fetch_sdk_pkgs.py
python fetch_buildtools_win.py
powershell -ExecutionPolicy Bypass -File build_apk.ps1
```

产物位于 `dist/maimai-offline.apk`。

## 致谢

- [CrazyKidCN/maimaiDX-CN-songs-database](https://github.com/CrazyKidCN/maimaiDX-CN-songs-database)
- [nearcade（Naptie/nearcade）](https://github.com/Naptie/nearcade)
- [MaimaiData](https://github.com/PaperPig/MaimaiData)
- [Unionapp（ReiUnion）](https://union.godserver.cn/)
- [水鱼查分器（Diving-Fish）](https://www.diving-fish.com/maimaidx/prober/)
- [落雪查分器（LXNS）](https://maimai.lxns.net/)
- [DXRating / dxdata](https://dxrating.net/)
