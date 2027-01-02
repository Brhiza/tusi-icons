# 吐司图标包框架

Android 图标包框架，客户端界面基于 Kotlin + Jetpack Compose + [橘子 UI](https://github.com/Brhiza/orange-ui)（`orange-ui`），提供启动组件映射、个性版 APK 签名及静态主题导出。当前支持全部已启用产品分支动态接入（由 `tusi-icons-studio/studio/styles.json` 的 `order`、`tier`、`qa` 字段与各分支 `pack.json` 共同驱动），包括 [吐司拟物](https://github.com/Brhiza/tusi-icons/tree/pack/toast) · [吐司方糖](https://github.com/Brhiza/tusi-icons/tree/pack/sugar) · [吐司像素](https://github.com/Brhiza/tusi-icons/tree/pack/voxel) · [吐司轻拟物](https://github.com/Brhiza/tusi-icons/tree/pack/light) · [吐司玻璃](https://github.com/Brhiza/tusi-icons/tree/pack/glass) · [吐司方物](https://github.com/Brhiza/tusi-icons/tree/pack/fangwu) 等。

## Java

`PackMapping` 合并内置映射和手选结果。`ApkV2Signer` 使用调用方的密钥签署自有 APK。`ThemeArchive` 输出 ITZ、MTZ、HWT、HNT、ColorOS THEME 或 PNG ZIP。渲染时按 `Format.canvas()` 和 `Format.inset()` 取画布与留边。

## 统一构建

在 macOS 或 Linux 准备 JDK 17、Python 3.9+ 和支持 WebP 的 Pillow 11+。在 main 统一使用 `./tusi check`（等价 `./build.sh check`）检查映射、主题、新 ID 规范和构建逻辑。打包另需 Android SDK 36（compileSdk 36 / minSdk 26 / targetSdk 34）、Gradle 8.14.3（内置 wrapper）及调试密钥，可用 ANDROID_HOME 指定 SDK。

产品分支运行 `./build.sh debug`。构建通过固定 `.gradle-stage/` 增量同步与 `org.gradle.caching=true` 加速 Gradle 复用，共用 `dist/.images-cache.json` 按路径前缀与包名隔离复用主图、系列与原版 WebP/PNG 判定结果，并通过 `dist/.grade-cache.json`、`dist/.series-grade-cache.json` 与 `dist/.smartisan-norm-cache.json` 对校色和原版归一化产物增量复用，仍对最终包核验图像尺寸与画质、抽样重算校色与归一化并验证签名、映射和自选包。厂商主题限制、系统别名与兜底规则统一收口在 `design/theme-vendors.json`。删除缓存或运行 `./build.sh debug --no-cache` 可全量重做。`./build.sh release` 需要独立的本机正式签名，只生成本地产物。

渠道别名通过 `res/values/alias_icons.xml` 声明单跳资源引用，避免在主包与自选包重复存放相同图像。自选模板（`TPL1`）仅保留差异资源表、清单与 `classes.dex`，启动图标与 `res/xml/drawable.xml` 导出时直接复用主包字节以保持校色一致。

公共工具函数（TSV 读取、`appfilter.xml` 解析、SDK 定位、按需写盘与硬链接）收口在 `framework/common.py`，各产品来源完整性统一使用 `tools/check_pack_sources.py <style>` 核验。日常调度入口收口在 `./tusi`（`status` / `check` / `audit` / `sync` / `verify` / `build` / `bump` / `clean` / `new-pack` / `adapt` / `community` / `theme` / `assets`），所有测试统一放在 `tests/`，适配证据统一收口到 `design/evidence/`（`components-historical.tsv`、`components-oem.tsv`、`components-feedback.tsv`、`manifests.tsv`、`vivo-review.tsv`）。新图标 ID 须为 `app_<slug>` 或 `generic_<slug>`（小写字母、数字与下划线，历史 ID 保持不变）。

新增风格直接运行 `./tusi new-pack <风格键> --name <吐司名称>`（可加 `--grade`、`--smartisan`、`--register-studio`、`--dry-run`），自动从 `main` 创建稀疏产品分支与 worktree，无需再整份复制占位图或拟物历史表。公共适配数据（`assets/catalog.tsv`、`assets/appfilter.xml`、`assets/aliases.tsv`、`assets/launcher-labels.tsv`、`assets/no-launcher.tsv`、`assets/search-aliases.tsv`、`assets/series-icons.tsv`、`design/oem-packages.tsv`、`design/evidence/*.tsv`）统一在 `main` 维护一份，衍生 XML 与 `toast_self` 自身包名在构建时通过 `framework/pack_data.py` 动态生成，不提交进分支。根目录 `pack.json` 配置风格键、更新服务标识、是否校色和可选字段 `smartisan`（默认仅 `toast`、`light` 为 `true`，其余风格为 `false` 且自动剥离 `assets/smartisan/`、`official-*.tsv`、相关界面与原图列）、`release_mode`（`full` 或 `on_demand`，缺省为 `full`，`new-pack` 默认写入 `on_demand` 与 `tier: "developing"`）。共享常用应用分级表为 `design/core-apps.tsv`（以表为准，当前 T1 160 + T2 232 = 392 枚）。`on_demand`（邮件按需适配模式）正式构建要求全部现存 PNG 均通过来源核验且全部 **T1** 常用图标定稿就绪，其余应用按用户邮件反馈持续增补；`full` 模式与 `toast` 主包仍强制全目录定稿。拟物保留历史包名和文件名。

公共修改通过 `./tusi sync [all|release|developing|<风格键>]` 从 `main` 合入各产品分支，运行 `./tusi audit` 检查全部产品代码一致性及身份冲突。在产品目录运行 `python3 tools/compare_packs.py 另一产品目录` 核对适配范围。

## 社区投稿与开源授权

客户端内置「用户上传」广场、贡献榜 / 热门榜与「适配上传」（支持相册选图、导入已自选图、导入/导出 `.zip` 压缩包并邮件投稿至 `tusiicon@163.com`）。社区图标与台账独立存放在公开仓库 `Brhiza/tusi-community`，APK 不再内置社区图片，客户端通过官网注入的统一 `mirrors.json` 镜像源加速拉取并回退 `tusi.cc`。投稿须勾选同意开源共创与公开分发声明（`TOAST-COMMUNITY-ATTRIBUTION-v1`）；维护者通过 `./tusi community review|inspect|approve|revoke|edit-author|set-icon|rebuild|publish|export-site` 管理。说明见 [assets/community/README.md](../assets/community/README.md)。

## 电脑端导出

使用 Python 3.9+ 和 Pillow 9.1+，从吐司格式的 APK 导出 ITZ、MTZ、HWT、HNT 或 ColorOS THEME 轻量完整主题壳。

```sh
python3 framework/export_themes.py input.apk output.hwt --title 吐司拟物 --author Brhiza --version 1.9.8
```

产物均写入完整 Local File Header（无 Data Descriptor）、DOS 属性与显式空目录项，并自动去重大小写冲突包名、读取 `assets/aliases.tsv` 归并渠道别名、按厂商上限控容（HNT ≤96 MiB、HWT ≤192 MiB、ITZ ≤2000 图 / ≤240 MiB、MTZ/THEME ≤240 MiB）。HWT、HNT、ITZ、MTZ 与 Magisk 额外按完整 Activity 类名救回同包多图应用（跨包共享 Activity 时仍保留各自包级兜底，拨号包优先电话图标）；五类厂商格式均自动补齐官方历史系统别名（含 HarmonyOS 5/6 `com.huawei.hmos.*`/`com.ohos.*`、ColorOS 17 `allApps.xml` 与 OriginOS 7 系统应用），按需包缺失厂商独立 ID 时自动用通用系统图标兜底（绝不覆盖已有专属图或用户手选），MTZ 与非 vivo Magisk 额外补齐 12 枚桌面开关（`status_bar_toggle_*`）及系统包兜底（对齐官方 v17 模板全部 117/117 项实际应用/开关）。ColorOS 默认对齐 `EditorVersion=17000`（ColorOS 17，支持 `--color-editor 14000..17000`，手机端自动读取 `ro.oplus.theme.version`），使用 `oppo_default_wallpaper.jpg`/`oppo_default_keyguard_wallpaper.jpg`、`<packageInfo>` 仅声明真实存在的模块（`com.android.mms` OS16–17 为 `007`，拨号/设置/联系人/闹钟/浏览器为 `002`），`allApps.xml` 对同图标 key 共享去重并剔除官方黑名单 `com.google.android.apps.messaging`，完整主题同步对齐 `HeyTapThemeEditor 6.3.5`（OS17 `contact_theme_version=0`、流体/凝光控制中心保护、状态栏 `stat_sys_location.png` 与锁屏底部超声波指纹规避区；注意主题商店 17.27+ 收紧本地 `.theme` 导入，仅换图标优先安装个性版 APK）；MTZ 与 Magisk（非 vivo 模式下）静态图标严格控在 ≤224 px、写入 `<resourceType>theme</resourceType>` 与强对应版本的 `uiVersion`/`miuiAdapterVersion`（`≤14 → 2.0`、`15–16 → 3.1`、`≥17 → 3.3`）、默认采用精简的澎湃 OS 标准 `transform_config.xml`（仅含 `SupportLayerIcon`、`UseDynamicIcon` 与 `ConfigIconMask`，省略老版 `<PointsMapping>` 与 `54dp` 约束以防「设置 → 桌面」闪退；检测到 MIUI ≤ 14 设备或命令行传 `--ui 14` 时自动切换回经典 MIUI 模式），开启未适配遮罩时同步写入官方 `icon_pattern.png`，并自动补齐单遍闭合的 HyperOS 历史系统别名；小米完整全局主题对齐官方 XiaomiThemeEditor v1.6.5（共 29 组模块，含 AOD 为 30 组），涵盖新增的 `com.miui.fliphome`（MIX Flip 小折叠外屏桌面）、`com.android.systemui` 166 张三态（常态/`_darkmode`/`_tint`）+ HyperOS 3–4 镂空电池/VoNR/卫星状态栏与 `use_status_bar_tint=true`、`miui.systemui.plugin` v17 控制中心卡片 9-patch 与受限/不可用/加减标状态图、`com.android.contacts` 双卡拨号（`dialer_btn_call_bg.png`、`dialer_btn_call_sim1/2_bg.9.png`、透明 `sim_1/2.png`、`sim1/2_new.png`、v17 `dial_num_*.png` 及 6 项 `integer`）、`com.android.mms` `recent_recipient_text_bg_color` 与 OS4 底部导航栏 `miuix_navigator_default_color_mode`、`com.miui.home` 避开毛玻璃文件夹位图覆盖、`lockscreen` 60fps 锁屏，仅图标 MTZ 写入最小空 ZIP `com.miui.home` 占位及 `en_US_*` 预览图；HWT/HNT 默认导出纯 ASCII 下划线文件名（防商店按时间戳重复新建），采用 2160×2160 方形主壁纸，华为 HWT 对齐官方 `Theme Studio 11.0.20.310`（`hwt-template/12.0`）补齐 `preview-foldable/` 与 `preview-tablet/` 完整横竖预览、深色壁纸联动、播控中心 `com.huawei.mediacontroller` 与 `com.android.mms` `v_bg_4.9.png`（适配 EMUI 10–12 / 鸿蒙 2–4，纯血鸿蒙 5/6 暂不支持本地 `.hwt` 导入）；荣耀 HNT 对齐 MagicOS 7–11，省略 `<screen>` 标签兼容双屏、完整主题声明 `extraContentFlag="1"`（仅图标为 `"0"`）、状态栏补齐 Wi-Fi 7（`stat_sys_wifi7_signal_0..4.png`，共 35 枚）、控制中心与独立通知中心校准通透流光对比度并稳控 ≤96 MiB；ITZ 默认 240 px（每边留 14 px），写入对齐 OriginOS 4–7 的 `launcher/iconsize.xml`、`launcher/xxxhdpi/iconsize.xml` 及 4 张零裁切防回退应用分身角标（`launcher/clone_flag_*.png`，仅图标与完整主题同步输出），完整主题锁屏改用 `#screen_height` 锚定适配 vivo X Fold 6 折叠屏内屏与平板，补齐 ROM 17 设置页/深色模式对称键与 OS7 Wi-Fi/VoWiFi 状态栏（384 枚），加 `--vivo-compat` 导出 192 px（OriginOS 7 2026-12 更新起仅换图标亦支持原生安装个性版 APK）；可用 `--max-icons` 指定更小的图标数量上限。导出后导入系统并在「混搭」中只选「图标」（完整主题可整包应用或按需混搭）。第三方主题包可能触发各厂商系统校验、试用限制或拦截，属系统限制，请自行搜索对应机型的导入教程。

可用独立体检工具对导出包执行跨厂商合规检查（对标 HomeTint、VFont、originos-itz-theme-studio、android-theme-tool、miui-perfect-icons），全 5 厂商同步核验：小米 `uiVersion`↔`miuiAdapterVersion`、`<resourceType>theme</resourceType>`、80 MiB 设计师站上限 warning、v17 模块与 166 枚状态栏及 Magisk 脚本；ColorOS 17 `contact_theme_version=0`、流体/凝光控制中心保护、横向电池/数字时钟门禁与信号 17 枚全有全无组；华为 `com.huawei.mediacontroller`、折叠屏/平板预览与 `v_bg_4.9.png`；荣耀大/小主题 `extraContentFlag`、通知中心 `magic_color_text_primary` 与 Wi-Fi 7 状态栏；vivo `BBKTheme` 顺序嗅探、4 画布 0-npTc 分身角标、ROM 17 设置键与折叠屏响应式锁屏：

```sh
python3 tools/audit_themes.py output.hwt output.itz output.mtz output.theme [--color-editor 17000] [--strict] [--json]
```

输出文件名以 `magisk.zip` 结尾（或加 `--magisk`）可导出 Magisk / KernelSU / APatch 通用模块（自动识别 MIUI / HyperOS 与 OriginOS，兼容 HyperOS 3–4 / Android 17 独立分区 `/mi_ext` 及 OriginOS 7 多分区 `/product` `/system_ext` `/vendor` `/vgc` 与 `ro.vivo.os.version` 探测，通过 `.skip_seed` 防止原厂静态图覆盖动态图标、挂载前自动修复 SELinux 上下文，并安全清理桌面与小米应用商店云图标缓存而不锁目录）；加 `--vivo-style` 输出 OriginOS 留边版本。

### 可选动态图标支持（`--dynamic-icons`）

在产品导出弹窗或电脑端命令行加 `--dynamic-icons` 开启。底层采用单源素材协议（全部可选，缺哪组自动跳过，绝不写出空目录或损坏引用）：

- **动态日历（双模式）**：若包内已含完整 `calendar_d1..31`（如拟物 / 方糖 / 像素），小米 MTZ/Magisk 写入 `fancy_icons/{com.android.calendar,com.xiaomi.calendar}/calendar_d_1..31.png` + 官方 v2 `manifest.xml`（`version="2"`、`screenWidth="1080"`、`resDensity="480"` 及 `TIME_SET`/`DATE_CHANGED`/`TIMEZONE_CHANGED` 广播绑定）、华为 HWT/荣耀 HNT 写入 `dynamic_icons/com.android.calendar/calendar1..31.png`（互斥省略背景底图与 launcher `theme.xml` 防撞字）、vivo ITZ 写入 `icons/dynamic_icon/com.bbk.calendar/1..31.png` + `manifest.xml`（`<dateimage>true</dateimage>`）、ColorOS 写入 `fancy_icons/ic_launcher_calender/`；若无完整 31 天成品，放入 `assets/dynamic/calendar_bg.png`（及可选 `calendar_bg_dark.png`、`calendar_digit_0..9.png`、`meta.json`）后支持全厂商底图模式，包括 vivo ITZ 的 `calendar_bg.png` + `{,dark/}calendar_bg_1x1_{0,1}.png` + `manifest.xml`（十进制 RGB 色值）与 HWT/HNT 配套桌面模块 `theme.xml`。
- **动态时钟**：`assets/dynamic/clock_dial.png`、`clock_hour.png`、`clock_minute.png`（及可选 `clock_bg.png`、`clock_second.png`）→ 支持 MTZ/Magisk（`fancy_icons/{com.android.deskclock,com.miui.deskclock}/` + v2 `manifest.xml` 与 `TIME_SET`/`TIMEZONE_CHANGED` 广播绑定）、HWT/HNT、ColorOS、vivo ITZ（`icons/dynamic_icon/com.android.BBKClock/`，自动将 12 点钟指针素材旋转 180° 对齐 OriginOS 6 点钟方向基准）。
- **动态天气**：`assets/dynamic/weather_bg.png`、`weather_sunny.png`（及可选 10 态天气图：`cloudy`、`overcast`、`fog`、`rain`、`heavy_rain`、`thunder`、`snow`、`night_clear`、`night_cloudy`）→ 支持 MTZ/Magisk（`fancy_icons/{com.miui.weather2,com.miui.weather}/` + v2 `manifest.xml` 与 `content://weather/actualWeatherData/{4,1}`）、HWT/HNT（`dynamic_icons/*.android.totemweather/`）与 vivo ITZ（`icons/dynamic_icon/com.vivo.weather/dynamic_weather_*.png`）。
- **配色元数据与定制数字字体**：`assets/dynamic/meta.json` 可选配置 `calendarDateColor`、`calendarWeekdayColor`、`calendarShadowColor`、`weatherTextColor`，以及排版与悬浮温度胶囊字段（`calendarUseBg`、`calendarDateX/Y/Size/Rotate`、`calendarDateStrokeColor/Width`、`calendarDateShadowColor/Dy`、`calendarAntiAlias`、`weatherTextSize`、`weatherPillY/Fill/Border/BorderWidth/Radius`）。放入精简数字子集字体 `assets/dynamic/digits.ttf`（仅含 `0123456789°-+ `，2–10 KB）后，导出全 6 格式时自动用 `calendar_bg.png + digits.ttf` 实时合成 31 张风格定制日历精灵图（`calendarUseBg: true` 可覆盖旧版 31 天图，华为/荣耀免生成 launcher 模块、vivo 输出 `<dateimage>true</dateimage>`），MIUI/Magisk 天气同时写入 `digits.ttf`、`fontPath="digits.ttf"` 与 `<Rectangle>` 温度胶囊。

`framework/build.py` 在检测到产品根目录存在 `assets/dynamic/` 时，除无损打入 APK `assets/dynamic/` 外，还会自动生成一加 / ColorOS 桌面原生动态图标所需的 `res/raw/{calendar,clock,weather}.xml` 并将图层写入 `res/drawable-xxhdpi/ic_dynamic_*.png`（不污染 `res/drawable-nodpi/`，不存在时零影响）。`tools/audit_themes.py` 同步校验 `UseDynamicIcon` 一致性、`manifest.xml` 合法性、禁止空动态目录、动态 PNG 尺寸与 HWT/HNT 桌面模块。

## 清理构建产物

在产品分支运行 `python3 tools/clean_dist.py` 预览待删的旧版 APK、临时实验目录与日志；确认后加 `--apply` 执行清理（保留当前版本正式/调试 APK、`.sha256`、`graded/`、`series-graded/`、图册与缓存索引）。

## 图标 WebP 压缩

使用支持 WebP 的 Pillow 11+（本机已安装 `cwebp` 时自动优先调用 `cwebp -sharp_yuv`，未安装时自动回退 Pillow；可用环境变量 `TOAST_WEBP_ENCODER=auto|cwebp|pillow` 覆盖）。运行 `python3 framework/icon_resources.py pack 校色后PNG目录 新的临时目录`（可选 `--quality`、`--alpha-quality`、`--method`），保留原始分辨率，打包前清洗透明通道隐形噪点（`α≤2→0` 并清零 RGB，`α≥250→255`），仅在体积更小且透明通道与可见画质通过阈值校验时使用 WebP（默认 `q=80`、`alpha_quality=70`；`glass / liuli / clearvoxel / spatial` 等半透明风格默认 `alpha_quality=75`，可在 `pack.json` 的 `webp_quality`、`webp_alpha_quality` 覆盖）。主图、系列图标与原版补充图统一走按需 WebP 压缩，启动图 `toast_self` 保持 PNG。运行 `python3 framework/icon_resources.py verify 主包.apk 校色后PNG目录` 逐张检查最终资源。主题导出兼容两种格式，输出仍为 PNG。

## 厂商与原图核对

在产品目录运行 `python3 framework/oem.py --csv oem.csv`。按 `design/oem-packages.tsv` 中的厂商和完整包名核对入口，前缀候选仅供复查。构建时从渠道别名生成原版补充列表，系统应用原图的依据保存在 `design/smartisan-firmware.tsv`。

原版库可独立于原创目录扩充。`design/smartisan-library.tsv` 每行依次为包名、原图 ID、名称、分类、适配目标、资源地址或路径、元数据地址或类型、日期或机型、原图 SHA-256。目标为稳定 ID 时只替换该包下对应的用途，`*` 仅供尚无映射且在设备上只有一个可见入口的包使用，`=` 仅允许已核实的精确入口，`-` 保留为手选。发现不同应用共用包名且没有可信入口时，保留名称依据，将对应原图设为手选，避免自动误配。新入口落入已有 `*` 规则时需复核目标。`design/smartisan-roles.tsv` 记录通用用途的稳定 ID 和原图 ID。构建自动生成手选列表和优先规则。

历史名称和入口分开维护。`design/smartisan-labels.tsv` 依次为包名、核对状态、搜索别名和依据。状态 `record` 表示有目录记录，`visual` 表示按标识、包名或公开资料辨认，`pending` 表示旧名待核验，仅此类会尝试读取已安装应用的系统名称。`design/smartisan-components.tsv` 保存包名、完整启动类、来源，按补充库的默认原图生成精确入口。手选优先，关闭锤子优先时不加入补充入口。

入口来源用逗号分隔。`apk` 对应 `design/smartisan-apks.tsv` 的包名、启动类、类型、版本、历史地址、原始清单 SHA-256、整包 SHA-256 和签名证书 SHA-256。末两列为 `-` 表示仅核对了清单。其余新增来源在 `design/smartisan-tables.tsv` 按代号记录固定版本的 XML 地址和 SHA-256。历史记录不能保证当前版本仍使用该入口。
