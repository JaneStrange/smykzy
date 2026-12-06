<p align="center">
  <img src="app/src/main/assets/course_schedule_icon_simple.svg" alt="三明医科院图标" width="96">
</p>

<h1 align="center">三明医科院</h1>

<p align="center"><strong>课表、通知、一卡通，一个 App 搞定。</strong></p>

<p align="center">最新版本 <strong>1.2.25</strong>（versionCode 36） · <a href="https://github.com/JaneStrange/smykzy/releases/latest">下载 APK</a> · <a href="https://github.com/JaneStrange/smykzy/releases">全部版本</a></p>

三明医科院是三明医学科技职业学院学生的校园服务客户端，可以查看与自动同步课程表、汇总学习通通知与待办、给课程记笔记，并提供易校园（校园卡）、校趣多（校园网）、驿点餐（食堂点餐）、胖乖生活（宿舍热水与洗衣）等第三方服务的统一入口。

| 课程 | 校园服务 |
| :---: | :---: |
| <img src="docs/screenshots/schedule.png" width="240" alt="课程表与下一节课提醒"> | <img src="docs/screenshots/service.png" width="240" alt="校园服务入口页"> |

## 功能

- **自动更新的课程表**：从三明医学科技职业学院教务系统（`http://smykzy.cn:8003`）同步课程，显示时间、教师、教室与下一节课倒计时，按三明校区冬季作息排布 10 节课。
- **学习通通知中心**：登录后抓取作业、签到与课程公告，归并成待办、课表异动与通知原文三页，支持后台提醒、搜索与归档。
- **课程笔记**：在课程详情里记作业、课堂笔记与考点，支持图片和定时提醒。
- **手动添加课程**：直接在课表网格上点选与拖拽排课。
- **校园服务**：易校园（校园卡余额、充值、缴费）、校趣多（校园网套餐与流量）、驿点餐（食堂点餐二维码）、胖乖生活（宿舍热水、直饮水、洗衣机）的统一入口，账号由各服务自己管理。
- **课程洞察**：按时段、早晚课与学费口径统计本学期负荷。
- **桌面组件**：2×2「下一节课」与 4×2「下一节课 · 今日概览」，按上课、课间、结课、无课切换显示，适配澎湃 OS 等系统的标准 AppWidget 尺寸。
- **检查更新**：读取本仓库 GitHub Releases 的最新版本与更新说明，内置镜像兜底，可直接下载安装包。

| 我的 | 关于 |
| :---: | :---: |
| <img src="docs/screenshots/profile.png" width="240" alt="我的页面：课程与同步、校园服务、其他设置"> | <img src="docs/screenshots/about.png" width="240" alt="关于页：浅底校徽、版本号与检查更新"> |

| 深色课程表 | 课程洞察 |
| :---: | :---: |
| <img src="docs/screenshots/schedule-dark.png" width="240" alt="深色模式下的课程表"> | <img src="docs/screenshots/insights.png" width="240" alt="课程负荷与学费统计"> |

## 使用

运行环境为 Android 8.0（API 26）及以上。当前 Release 构建仅包含 `arm64-v8a`，适用于 64 位 ARM 设备。

### 初次设置与课表同步

1. 打开应用，按「欢迎 → 教务 → 通知 → 偏好 → 完成」进行初次设置。
2. 使用学号和教务密码登录，等待首次课表获取完成。
3. 核对「第一周第一天」、学期周数和上课时间，再按需要开启周末显示。
4. 在「我的 → 同步与数据」查看同步状态、手动同步或打开「课程表洞察」。

开启自动更新需要在教务登录时勾选「记住密码并自动更新课表」。后台任务按 6 小时间隔调度，实际执行时间受网络和系统后台限制影响。

| 欢迎与设置流程 | 课表偏好 | 同步与数据 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/welcome.png" width="240" alt="欢迎页面与初次设置"> | <img src="docs/screenshots/welcome-preferences.png" width="240" alt="周末显示、自动更新及学期作息设置"> | <img src="docs/screenshots/sync-settings.png" width="240" alt="同步状态、立即同步与课表洞察入口"> |

教务同步适配三明医学科技职业学院的正方教务系统（HTTP，非标准端口 8003，路径 `/jwglxt`），学校地址写在 `app/src/main/python/schedule_bridge.py` 与 `SettingsStore.DEFAULT_BASE_URL` 中；更换学校需要同时修改这两处和作息表。

教务密码使用 Android Keystore 管理密钥，通过 AES-GCM 加密保存在本机；课表同步直接连接学校教务系统。

### 校园服务

底部「服务」页把第三方校园服务收在一处。易校园支持站内登录查校园卡余额（`data/yxy/`），其余仍是跳出到各自的 App / 小程序 / 网页。

| 服务 | 提供方 | 用途与打开方式 |
| --- | --- | --- |
| 易校园 | 正元智慧 / 云马智慧 | 校园卡余额、充值、消费明细，学费与水电缴费；站内可登录查余额，充值与缴费仍拉起原生 App |
| 校趣多 | 卓智网络 | 校园网套餐、剩余流量、上网密码与报修；主体是微信 / 支付宝小程序，也可打开卓智智慧校园门户 |
| 驿点餐 | 新大陆国通星驿（星驿付） | 食堂档口与包厢团餐点餐、扫码买单；应用内展示门店二维码（`yhk.postar.cn?businessId=3000000203`），微信扫码直达「三明市沙县区职教园第二食堂」，也可保存二维码到相册 |
| 胖乖生活 | 杭州企鹅科技 | 宿舍热水、直饮水、洗衣机、吹风机；点入口直接拉起胖乖生活 App（`com.qiekj.user`），扫设备二维码取水结算 |

易校园的网关是 `https://compus.xiaofubao.com`（App 内置的 app.yunmazhihui.com 已停用），登录密码算法为 `base64(RSA/PKCS1(md5hex(密码)))`，取公钥与登录必须用同一个 `deviceId`。密码登录本身不需要验证码（验证码只属于「验证码登录」入口）。查明的真正卡点是**单设备在线**：账号同一时刻只认一台设备，官方 App 登录期间，任何第三方 deviceId 发起的密码登录都会被拒（`205 设备变更`）；官方 App 退出登录后，同一个密码可立即登录成功并拿到 token 与完整档案。但由于 `/compus/**` 业务接口另有设备/签名级鉴权（登录 token 在 `/login/*` 有效、在 `/compus/*` 一律 `204 登录已过期`），站内余额在普通权限下仍取不到，页面按 205 给出退登提示并提供「打开易校园查看余额」。校趣多需要微信 code 换 token，驿点餐只有小程序，胖乖生活直接拉起官方 App（`com.qiekj.user`），三者都只做入口。

### 学习通通知

学习通账户与教务账户相互独立，可在初次设置的「通知」步骤或「我的 → 学习通账户」中登录。登录使用学习通手机号与密码；若平时只用短信登录，需要先在官方 App 设置密码。

- **首页卡片**：默认展示最新未读通知；距下一节课 30 分钟内自动切换到课程模式，也可上下滑动或点右上角胶囊切换。
- **待办**：同一份作业被重复提醒多次只占一张卡，标出提醒次数并显示最近一次时间；作业与考试分别按截止时间倒计时。
- **课表异动**：调课、互调、停课与「另行通知」类公告分四类呈现。写明「改到哪天第几节」的公告可直接点「改课表」，进入时新时间与新教室已预填在课表网格上。
- **通知原文**：可按未读、作业/测验、签到、课程公告筛选，也可用关键字搜索；点击通知原地展开全文、截止时间与学习通跳转入口，支持归档。
- **后台提醒**：默认每 30 分钟检查一次新通知，首次登录只建立基线，不会为历史未读批量推送。
- **本地已读**：「全部已读」与归档只覆盖本机显示，不回写学习通服务端。

| 待办 | 课表异动 | 通知原文 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/notice-center.png" width="240" alt="按作业归并后的待办列表与倒计时"> | <img src="docs/screenshots/notice-change.png" width="240" alt="调课公告的原定与新安排对比"> | <img src="docs/screenshots/notice-raw.png" width="240" alt="可按分类筛选与搜索的通知原文列表"> |

### 课程笔记

在课程表点任意一门课进入课程详情，即可在下方「课程笔记」里记作业、课堂笔记与考点。

- **三种类型**：同一条笔记可标为作业、笔记或考点，用颜色区分，列表按提醒时间与更新时间排序。
- **文字与图片**：可以写正文，也可以从相册插图；图片会复制到应用私有目录。
- **查看与编辑分离**：点列表项先进入只读查看页，需要修改时再点编辑。
- **提醒**：可选「今晚 20:00」「明天 8:00」等快捷时间，也可自定义；到点发系统通知，点通知直接回到该课程详情。

| 课程详情与笔记 | 笔记编辑 | 自定义提醒 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/course-detail.png" width="240" alt="课程详情页与课程笔记入口"> | <img src="docs/screenshots/course-notes.png" width="240" alt="按作业、笔记、考点分类的笔记编辑页"> | <img src="docs/screenshots/note-remind.png" width="240" alt="自定义提醒日期与时间选择"> |

### 手动添加课程

点课程表右上角「＋ → 添加课程」进入画布排课模式，直接在网格上排课。

- 点空白格就地生成半透明草稿块，拖动可按涂抹范围调整节次。
- 拖草稿块上沿或下沿可拉长缩短，拖主体可换天换节。
- 只有网格里点不出来的内容才留在底部表单：课程名、教室、教师与周次预设。
- 与已有课程撞时间时草稿块转红并提示，可一键跳到最近的空位。

### 桌面组件

长按桌面空白处，在系统组件列表中找到三明医科院，添加「下一节课」或「下一节课 · 今日概览」。组件读取本地课表，点击课程可进入应用查看详情。

应用内「服务 → 桌面 → 下一节课小组件」提供引导卡片，展示两种尺寸的真实预览与手动添加路径；小米 / 澎湃 OS 的入口在「添加小部件 → 安卓小部件 → 三明医科院」分组。

| 2×2「下一节课」 | 应用内添加引导 |
| :---: | :---: |
| <img src="docs/screenshots/widget-soon.png" width="240" alt="2×2 组件显示即将上课的倒计时与教室"> | <img src="docs/screenshots/widget-active.png" width="240" alt="服务页引导弹窗，展示两种尺寸的真实预览"> |

## 检查更新

「我的 → 关于 → 检查更新」调用 GitHub Releases API（`https://api.github.com/repos/JaneStrange/smykzy/releases/latest`）读取 `tag_name`、`body`、`html_url` 与 APK 资产地址，与本地 `versionName` 比较后提示升级。仓库地址由 `app/build.gradle.kts` 的 `UPDATE_REPO_OWNER` / `UPDATE_REPO_NAME` 注入 `BuildConfig`，换仓库只改这两个字段。

网络受限时依次尝试 `api.github.com`、`api.kkgithub.com`、`gh-proxy.com` 三个入口，首个成功即返回；仓库尚未发布版本时单独提示「还没有发布过版本（或仓库未公开）」，不再误报网络故障。

## 从源码构建

### 环境要求

以下命令在 Windows PowerShell 中执行，工作目录为项目根目录。

| 项目 | 要求 |
| --- | --- |
| JDK | 17，配置 `JAVA_HOME`，或使用 Android Studio 的 Gradle JDK 设置 |
| Android SDK | Android SDK Platform 36、Build Tools 36.0.0、Platform Tools |
| Gradle | 使用仓库内 Wrapper，版本为 8.14.3 |
| Python | Chaquopy 内嵌 Python 3.13；教务 SDK 从 `vendor/` 中的 wheel 安装 |

用 Android Studio 打开项目并配置 SDK 路径，或在本机 `local.properties` 中设置 `sdk.dir`。

### 构建与安装

```powershell
# 构建调试包
.\gradlew.bat :app:assembleDebug

# 通过 ADB 安装到已连接的设备
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

Debug 构建包含 `arm64-v8a` 和 `x86_64`。应用包名与 namespace 均为 `cn.smykzy.xyfw`。

### 离线演示

项目提供独立的 Demo 构建（`cn.smykzy.xyfw.demo`），使用示例数据展示界面，无需真实账户，且移除了网络权限。

```powershell
.\gradlew.bat :app:assembleDemo
adb install -r .\app\build\outputs\apk\demo\app-demo.apk
adb shell am start -S -n cn.smykzy.xyfw.demo/cn.smykzy.xyfw.demo.DemoActivity
```

演示入口支持通过 `screen` 参数选择页面（`welcome`、`login`、`service`、`profile`，省略时打开课程表）：

```powershell
adb shell am start -S -n cn.smykzy.xyfw.demo/cn.smykzy.xyfw.demo.DemoActivity --es screen service
adb shell am start -S -n cn.smykzy.xyfw.demo/cn.smykzy.xyfw.demo.DemoActivity --es screen welcome --ei step 3
```

### Release 签名

```powershell
Copy-Item .\keystore.properties.example .\keystore.properties
```

将自己的密钥库放到本机，在 `keystore.properties` 中设置 `storeFile`、`storePassword`、`keyAlias` 和 `keyPassword`，然后构建：

```powershell
.\gradlew.bat :app:assembleRelease
```

输出位于 `app/build/outputs/apk/release/`。未配置有效密钥库时生成未签名 APK。

正式发布版使用 `timetable-release.jks`（别名 `smykzy`，RSA 2048，SHA-256 `25ded1539de0af16d0fb102076750d8d6adc15ff1b649d9fb5776362ead10f3d`），证书 DN 为 `CN=JaneStrange, OU=Android, O=smykzy, L=Sanming, ST=Fujian, C=CN`。密钥库与 `keystore.properties` 均不入库（已在 `.gitignore` 中），自行构建请使用自己的密钥签名。

Release 构建开启 R8 混淆与资源压缩，仅包含 `arm64-v8a`，1.2.25 产物约 28.7 MB。正式签名与此前的调试签名不兼容，从调试包切换必须卸载重装。

### 测试

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

现有单元测试覆盖学期与周次计算、课表缓存、初次设置进度、学习通通知解析与待办归并、组件尺寸计算等逻辑。

## 项目结构

```text
app/src/main/
├── java/cn/smykzy/xyfw/
│   ├── data/       课表同步、学习通通知抓取、本地存储
│   ├── notify/     课程笔记的精确闹钟提醒
│   ├── ui/         课程、笔记、学习通通知、校园服务、设置及统计界面
│   └── widget/     桌面组件与状态更新
├── python/         教务系统 Python 桥接层
└── res/            Android 资源与组件布局
app/src/demo/       离线演示入口与示例数据
app/src/test/       单元测试
docs/screenshots/   界面截图
gradle/             Wrapper 与依赖版本配置
scripts/            构建辅助脚本（图标生成、校徽矢量化）
vendor/             随仓库提供的教务 SDK 与许可证
```

界面使用 Kotlin、Jetpack Compose 和 Material 3；本地设置使用 DataStore，后台同步使用 WorkManager，笔记提醒使用 AlarmManager，教务同步通过 Chaquopy 调用 Python SDK。

## 许可证

本项目采用 MIT 协议，Copyright (c) 2026 JaneStrange / 三明医科院 contributors，见 [LICENSE](LICENSE)。
本项目基于 [Youwu](https://github.com/f3ngka0/youwu) 的 MIT 许可版本改造（上游版权归 Youwu contributors），第三方组件许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

- 项目主页：https://github.com/JaneStrange/smykzy












