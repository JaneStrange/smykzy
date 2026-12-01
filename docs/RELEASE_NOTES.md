# 三明医科院 1.2.8

这一版仍无功能变更，把 1.2.7 的素材与文档工作收尾，并清理仓库里的临时目录。

## 文档与仓库

- `docs/SCREENSHOTS.md` 已按真实采集环境（真机 Redmi 24129RT7CC，HyperOS 3 / Android 17）与当前 17 张截图重写，界面清单已剔除不存在的旧图。
- 新增 `docs/RELEASE_NOTES-1.0.md`、`docs/RELEASE_NOTES-1.2.6.md`、`docs/RELEASE_NOTES-1.2.7.md`；历史版本说明统一加了归档提示，说明喝水、洗澡等功能已在后续版本调整或移除。
- 清空本地临时工作目录 `.apkwork`（约 1.4 GB），该目录本就在 `.gitignore` 中，不影响仓库内容。

## 沿用 1.2.7

- README 全部截图来自 1.2.6 真机实拍；桌面组件区只保留 2×2 组件预览与应用内引导两张真实图。
- `course_schedule_icon_simple.svg` 与「关于」页同款：浅灰蓝圆角底 + 深蓝校徽原矢量路径。
- 桌面启动图标为白底小前景，应用内「关于」页使用原始 `ic_launcher_foreground`。

安装要求：Android 8.0 及以上；正式安装包仅包含 `arm64-v8a`，沿用 1.2.6 起的发布签名，可直接覆盖升级。
