# 三明医科院 1.2.7

这一版没有改动功能，只把仓库里的截图、图标与文档对齐到当前 1.2.6 的实际界面。

## 截图全部重采

- 用 `cn.smykzy.xyfw.demo` 演示包在真机（Redmi 24129RT7CC，HyperOS 3 / Android 17）逐页重拍：深色课表、通知中心（待办 / 课表异动 / 通知原文）、课程详情、课程笔记、笔记提醒、桌面组件预览。
- 早期基于模拟器、以及上游版本的旧界面截图（喝水、洗澡、旧版组件状态、旧版统计页）全部删除，README 只引用当前版本仍然存在的界面。
- 桌面组件区收敛为两张真实图：2×2「下一节课」组件选择器预览，以及应用内添加引导弹窗。

## 图标统一

- `app/src/main/assets/course_schedule_icon_simple.svg` 改为「关于」页同款样式：浅灰蓝（`#E8EDF4`）圆角底 + 深蓝（`#14387E`）校徽原矢量路径，路径直接取自 `ic_launcher_foreground.xml`，不是重绘。
- README 顶部使用该 SVG；桌面启动图标仍是白底 + 缩小前景，应用内「关于」页使用原始的 `ic_launcher_foreground`，三者互不影响。

## 文档

- `docs/SCREENSHOTS.md` 按当前截图集与真机采集环境重写。
- 新增 `docs/RELEASE_NOTES-1.0.md`、`docs/RELEASE_NOTES-1.2.6.md`，旧版本说明作为历史归档保留。

安装要求：Android 8.0 及以上；正式安装包仅包含 `arm64-v8a`，使用 1.2.6 起沿用的发布签名，可直接覆盖升级。
