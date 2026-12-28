# Thumblight

[English](README.md) | **简体中文**

把 PC 游戏的手柄操作做成手游式触控的 Android 串流客户端，主要为《流放之路 2》（POE2）的手柄模式设计。

基于 [Artemis](https://github.com/ClassicOldSong/moonlight-android)（Moonlight Android 的增强分支）20.2.6，并移植了官方 [Moonlight](https://github.com/moonlight-stream/moonlight-android) 的部分修复。串流功能与它们相同，电脑端使用 [Sunshine](https://github.com/LizardByte/Sunshine) 或 [Apollo](https://github.com/ClassicOldSong/Apollo)。

![设置了图标和名称的 POE2 布局](docs/images/combat.png)

*示意图：背景不是游戏画面，图标是应用内置的。*

## 功能

- **每个按键完全独立**：位置、大小、形状、颜色、透明度、图标、名称、映射都单独设置。十字键是上、下、左、右四个按键，可以拆开放在任何地方。
- **任意映射**：手柄全部按键（包括背键、触摸板、摇杆方向）、键盘、鼠标、滚轮，以及 `LT+X` 这样的组合键。
- **按游戏和角色保存**：每个游戏可以有多个角色，每个角色一套布局，可以拖动排序。串流时自动打开该游戏上次使用的布局，游戏中可随时切换。同一个游戏的中文名和英文名会归到一起。
- **POE2 技能图标**：按中文或英文名搜索技能并用作按键图标；也可以从游戏画面里截取、导入图片和 ZIP 图标包，或让 AI 模型画。
- **手游式操作**：移动摇杆跟随手指出现；按住技能拖动就能控制施放方向（右摇杆），每个技能的触发方式可以单独选择。
- **战斗页和菜单页**：战斗时屏蔽按键之间的误触；切到菜单页后，直接点画面就是鼠标点击，适合整理背包和天赋树。
- **看清画面**：按住“按住隐藏按键”这个功能键，所有按键都会消失，松手恢复。期间按键照常有效，可以继续移动。在布局编辑器里点“添加 → 功能”就能加上它。
- **用手机当手柄**：在大屏幕上看画面，手机只负责操作，见[下文](#用手机当手柄)。
- **可视化编辑**：在串流画面上直接拖动和双指缩放，支持多选、对齐、撤销和重做。调整不透明度时面板会自动让开，直接看到按键在游戏里的实际效果。不串流时也可以竖着拿手机编辑：上面是横屏布局，下面是选项，点旋转按钮可以切换横屏或竖屏。
- **AI 助手**：告诉它技能和按键，它就能建好按钮、图标和整套布局；也能调整现有布局、解答和修改设置。改动先给你预览，由你决定是否应用。
- **设置按主题分页，可以搜索**，中英文和常见说法都能找到。
- **备份**：保存到文件或 WebDAV，也可以定时自动备份。布局还可以单独导出和导入，包括用到的图片。

| 编辑布局 | 选择图标 |
| --- | --- |
| ![编辑布局](docs/images/editor.png) | ![选择图标](docs/images/icons.png) |

| 竖屏编辑布局 | 设置 | AI 助手 |
| --- | --- | --- |
| <img src="docs/images/editor_upright.png" width="270" alt="竖屏编辑布局"> | <img src="docs/images/settings.png" width="270" alt="设置"> | <img src="docs/images/assistant.png" width="270" alt="AI 助手"> |

## 安装

在[最新版本](https://github.com/sunrisewestern/thumblight/releases/latest)里下载 `arm64-v8a` 的 APK。近几年的手机都用这个版本。支持 Android 5.0 以上，从画面截取图标需要 Android 7.0 以上。

本应用使用独立的应用 ID，可以和 Moonlight、Artemis 同时安装。1.0.0 及之前的版本名为 Moonlight Mobile，新版本可以直接覆盖安装，设置和布局都会保留，备份文件名仍以 `MoonlightMobile` 开头。

1.0.0 正式发布之前的构建使用另一把签名密钥，Android 不允许正式版直接覆盖安装。请先[备份](#备份)到文件或 WebDAV，卸载旧版，再安装正式版并恢复备份。电脑需要重新配对。

## POE2 快速上手

1. 电脑上安装并配对 Sunshine 或 Apollo，把 POE2 添加到应用列表。应用名称包含“Path of Exile 2”“POE2”或“流放之路2”时，会自动使用 POE2 布局。用其他名称时，在应用列表里长按该应用，选择“触控布局…”。
2. 串流前打开 **设置 → 触控按键 → 触控布局**，点“导入 POE2 技能图标”。
3. 开始串流。游戏检测到手柄后会进入手柄模式。
4. 点左上角的齿轮打开布局面板，再点“编辑布局”。点一个按键就能换图标、改映射或拖动位置。
5. 为新角色点“新建角色”，会复制当前布局，之后两套互不影响。也可以选“让 AI 按技能和按键生成”，见 [AI 助手](#ai-助手)。

### POE2 预设的键位

| 按键 | 作用 |
| --- | --- |
| 左侧区域 | 移动（左摇杆） |
| RB | 普通攻击 |
| A、X、Y、RT | 第一组技能 |
| LT + A、X、Y、RB、RT | 第二组技能 |
| B | 翻滚 |
| ← / → | 生命药剂 / 魔力药剂 |
| ↓ | 地图 |
| Menu / View | 菜单和背包 / 查看并修改键位 |

这些键位整理自社区资料，尚未在 1.0 正式版里逐个核对。如果和你的游戏不同，在编辑器里改映射，或在游戏里改键位即可。

### 拖动技能控制方向

按住技能往一个方向拖，应用会同时把右摇杆推向那个方向。什么时候施放由每个按键自己的“触发方式”决定：

| 触发方式 | 效果 |
| --- | --- |
| 拖动触发（技能和普通攻击默认） | 拖动时先不施放，手指停稳或松开后，朝当时的方向施放。手指不松就一直按住，期间可以继续转向。点一下，或按住不动 0.5 秒，则不带方向施放 |
| 松手触发 | 拖动时只瞄准，松手才施放一次 |
| 按住 | 一碰就施放，拖动只能改变之后的方向 |
| 开关 | 点一下保持按住，再点一下松开 |

“按住不拖动多久后施放”可以为每个按键单独调整，也可以改成松手才施放。不需要方向的技能，把“按住拖动”设为“无效果”，按下就会立即施放。也可以在编辑器里添加一个单独的右摇杆。

### 关于游戏规则

每次触摸只产生一次对应的按键操作，和实体手柄相同。应用不提供连发、宏或自动施放。

### 关于技能图标

技能名称和图标的版权归 Grinding Gear Games 所有，**不包含在本仓库和 APK 里**。点击导入，或让 AI 助手设置技能时，应用从社区提取的公开数据（[RePoE](https://github.com/repoe-fork/repoe)、[poe-art](https://github.com/pobredux/poe-art)、[poe2brain](https://github.com/lifan-builds/poe2brain)）下载到你的手机，仅供个人使用。

显示的中文名来自游戏的繁体中文数据，简体名称由字形转换得到。搜索和 AI 助手还认得英文名、大部分国服译名和玩家的常见叫法，例如“碎骨”“七伤破”和“Boneshatter”是同一个技能。

本项目与 Grinding Gear Games 没有任何关联。

## 用手机当手柄

电视、平板或另一台电脑显示游戏画面，手机只负责发送操作。布局、图标和拖动瞄准都和在手机上串流时一样。

![用手机当手柄](docs/images/gamepad.png)

电脑端需要使用 [Apollo](https://github.com/ClassicOldSong/Apollo) 或它的分支 [Vibepollo](https://github.com/Nonary/Vibepollo)，Sunshine 没有这个模式。

1. 在 Apollo 的网页里打开 **配置 → Input → 启用仅输入模式** 并保存，再到 **故障排除** 点 **重启 Apollo**，因为 Apollo 只在启动时读取这个设置。如果用的是 Vibepollo，请跳过这一步，并保持这个设置关闭：Vibepollo 一直提供这个模式，打开它只会在有游戏运行时把其他游戏藏起来。
2. Apollo 只给第一台配对的设备全部权限。如果这台手机不是第一台，打开 Apollo 的 **PIN 码** 页面，为它允许 **启动APP**、**手柄输入**、**鼠标输入** 和 **键盘输入**。
3. 在大屏幕上用本应用或任何 Moonlight 客户端启动游戏。如果用的是本应用，请在那台设备上关闭触控按键。
4. 在手机上打开这台电脑，点 **用手机当手柄**；也可以在电脑列表里长按这台电脑再选择。电脑上还缺什么设置，应用会逐条列出。

手机会查询电脑正在运行哪个游戏，并打开它的布局，之后换游戏也会跟着切换。如果游戏不在 Apollo 的应用列表里（例如从桌面启动的），请点齿轮，在面板里选择布局。

在战斗页，碰到按键之间的空白处没有任何作用。菜单页是触控板：滑动移动鼠标，点一下是左键，双指点一下是右键，双指滑动是滚轮。布局里没有切换按钮时，点齿轮也能切换页面。

退出这个模式只会断开手机，大屏幕上的游戏会继续运行。

## AI 助手

1. 在 **设置 → AI 助手** 里添加一个 AI 服务：Claude、OpenAI、Gemini、DeepSeek、通义千问、Kimi、智谱等，填入自己的 API 密钥并选择模型。也可以使用自己电脑上的 Ollama 或 LM Studio，以及任何兼容 OpenAI 或 Anthropic 接口的服务。
2. 在设置里、布局编辑器里（**AI** 按钮）或串流中（布局面板的 **AI 助手**）提问，例如“手机发热，想省电”“把技能按钮调大一点”。
3. 它提出的改动会逐条列出，布局还会显示预览图。点“应用”后才生效，也可以撤销。不存在的设置、按键和技能会被跳过并说明原因，点“让它修正”会让它重做。
4. 回答期间可以切到其他应用或锁屏。通知栏会显示它还在处理，也可以在那里停止；回答好后会再发一条通知。第一次使用时，系统会询问是否允许通知。对话会保留到应用被彻底关闭为止，例如内存不足时被系统清理。

### 让 AI 建按钮、图标和布局

打开 **设置 → 触控按键 → 触控布局 → 用 AI 生成布局**，写上技能和按键就够了：

> 碎骨 RT，大地震擊 LT，躍擊 Y，威嚇 RB，普通攻击 X，红药 ←，蓝药 →，回城 LB+↑，其他默认

| 想做什么 | 可以这样说 |
| --- | --- |
| 建整套布局 | 上面的例子。第一个技能放在右手拇指下的大按钮上，没提到的按键按游戏默认补齐 |
| 添加按钮 | “加一个回城按钮，LB+↑” |
| 设置技能 | “Y 换成跃击”。图标、名称和触发方式一起换好 |
| 调整位置和大小 | “按钮太挤，重新排列”“技能按钮大一点”。按钮之间不会互相盖住 |
| 做图标 | “给这个按钮画一个红色骷髅”，或附上游戏画面，说“用画面里的技能图标” |

在编辑器里先选中按钮，再说“这个按钮”就是指它。AI 只说明每个按钮的用途，位置、大小和触发方式由应用安排，所以小一些的模型也能用。从画面截取图标需要能看图的模型。

内置默认键位的只有 POE2，其他手柄游戏会补齐全部按键，但只显示键名。布局不会改变游戏里的键位，两边需要保持一致。

### 用 AI 画自己的图标

- **在对话里**：直接说想要自定义图标，像上表最后一行那样。
- **手动设置图标时**：在布局编辑器里点一个按钮，再点 **选择图标 → AI 画图**。写上想画什么，点“画”，满意就用，不满意就重画。默认填好按钮的名称。

默认由对话模型用简单图形来画。想要更精细的图标，在 **设置 → AI 助手 → 画图模型** 里选一个会生成图片的模型。它可以和对话用不同的服务，例如用 Claude 对话、用 OpenAI 画图。OpenAI、Gemini、SiliconFlow、OpenRouter、通义千问、智谱和 xAI 等服务有这类模型，Claude 和 DeepSeek 没有。

生成图片通常按张收费。对话里只有你要求画图标时才会画，每次回答最多 12 张，没有变化的图标不会重画。画失败时会先用简单图形代替，并说明原因。

### 用其他 AI 生成布局文件

想用应用以外的 AI 生成布局文件，把[这份说明](docs/touch-layout-for-ai.md)发给它。

### 隐私和费用

每次提问会把问题、应用设置、游戏和布局的名称、所选布局、屏幕信息和你附上的画面发送给你选择的服务。单独选择的画图模型只会收到图标的描述。费用由各服务收取。密钥加密保存在手机上，不会包含在提问内容里。

ChatGPT 账号登录沿用 OpenAI 的开源程序 Codex 的登录方式，OpenAI 并未向其他应用开放，随时可能失效，是否使用请自行决定。

## 备份

在 **设置 → 备份与恢复** 里可以备份到文件或 WebDAV（坚果云、Nextcloud、群晖等），也可以定时自动备份到文件夹或 WebDAV。备份包含全部设置、触控布局和图片、配置方案、AI 服务。

- 设置密码后，备份文件会加密，并包含 API 密钥和密码；不设密码的备份里没有这些内容。忘记密码就无法恢复。
- 换手机后，电脑需要重新配对。
- 恢复之前会自动保留当前配置，可以撤销。

## 构建

需要 JDK 17 或更高版本、Android SDK 36 和 NDK 27.0.12077973。

```sh
git clone --recursive https://github.com/sunrisewestern/thumblight
cd thumblight
./gradlew :app:assembleNonRoot_gameRelease      # APK 在 app/build/outputs/apk/
./gradlew :app:testNonRoot_gameDebugUnitTest    # 测试
```

正式版使用和 [RunAnalyzer](https://github.com/sunrisewestern/RunAnalyzer) 相同的签名密钥，密钥不在仓库里。在 `~/.gradle/gradle.properties` 里设置了 `HEALTHANALYZER_STORE_FILE`、`HEALTHANALYZER_STORE_PASSWORD`、`HEALTHANALYZER_KEY_ALIAS` 和 `HEALTHANALYZER_KEY_PASSWORD` 时，构建就会使用它。GitHub Actions 从同名的 Secrets 读取后三项，密钥文件本身来自 `RELEASE_KEYSTORE_BASE64`。要发布新版本，先增加 `app/build.gradle` 里的 `versionName` 和 `versionCode`，再推送版本号相同的标签，例如 `v1.2.0`。测试通过后会自动发布正式版，没有这把密钥则不会发布。只推送到 `main` 不会发布。

没有设置时，使用 `app/signing/shared.keystore` 签名。这是公开的密钥，只用来保证不同电脑构建的版本可以互相覆盖安装。如果要公开发布，请换成自己的密钥。

触控布局的代码在 [`app/src/main/java/com/limelight/touchlayout`](app/src/main/java/com/limelight/touchlayout)，AI 助手在 [`ai`](app/src/main/java/com/limelight/ai)，备份在 [`backup`](app/src/main/java/com/limelight/backup)，其余部分尽量保持与 Artemis 一致，方便合并上游更新。

## 许可和致谢

本项目按 [GPLv3](LICENSE.txt) 发布。

- [Moonlight](https://github.com/moonlight-stream/moonlight-android) 和 [Artemis](https://github.com/ClassicOldSong/moonlight-android)：GPLv3
- 内置图标来自 [Material Design Icons](https://pictogrammers.com/library/mdi/)：Apache 2.0
- 简繁对照表来自 [OpenCC](https://github.com/BYVoid/OpenCC)：Apache 2.0
