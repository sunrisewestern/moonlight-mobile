# 触控布局生成说明（给 AI）

把这份文件发给任意 AI，再告诉它技能和键位，它就能生成 Moonlight Mobile 可以直接导入的触控布局。目前有《流放之路 2》（POE2）的完整档案，其他游戏按[第 8 节](#8-添加新游戏)扩展。

> 应用里也有内置的 AI 助手，不用导入文件：打开 **设置 → 触控按键 → 触控布局 → 用 AI 生成布局**，或在布局编辑器里点 **AI**。这份文件用于应用以外的 AI。

用户像这样说就够了：

> 碎骨 RT，大地震擊 LT，躍擊 Y，威嚇 RB，一般攻击 X，红药 ← 蓝药→，回城 LB+↑，切换地图 LB+↓，切换任务 LB+→，其他都是默认。帮我生成一份 POE2 布局

以下内容写给 AI。对应应用版本 1.0.0、布局文件格式 2，核对日期 2026-12-25。

## 1. 你的任务

交付一个可以导入应用的 `.json` 文件和一张键位对照表。

布局里的按键只是替用户按下手柄、键盘或鼠标的键，不会改游戏设置，所以游戏里的键位必须和布局一致。每次触摸只触发一个键或一组同时按下的组合键，做不了宏、连发和自动施放，用户要求时请直接说明。

先看你能做什么，再选做法：

| 你的条件 | 做法 |
| --- | --- |
| 能运行 Python，也能联网 | 用附录 A 的脚本，技能图标是游戏原图 |
| 能运行 Python，不能联网 | 用附录 A 的脚本，技能图标改用 `glyph:` 内置图标 |
| 不能运行 Python | 以附录 B 为底稿，按第 4、5、6、9 节改写，把完整 JSON 交给用户 |

信息不全时按本文的规则补齐，并在回复里说明你补了什么。只有两种情况要先问用户：同一个键给了两个功能；查过之后仍认不出是哪个技能。

## 2. 读懂用户的话

- 技能和键的先后顺序不固定，“碎骨 RT”和“RT 碎骨”是一样的。
- `↑ ↓ ← →` 是十字键。“红药 ← 蓝药→”的意思是红药用十字键左、蓝药用十字键右，箭头不表示“对应”。
- `LB+↑` 是组合键，两个键同时按住。
- PS 手柄：L1/R1/L2/R2 是 LB/RB/LT/RT，×/○/□/△ 是 A/B/X/Y，Create（Share）是 View，Options 是 Menu，L3/R3 不变。Switch 手柄按位置换算：下 A、右 B、左 X、上 Y。
- 按键上的名称沿用用户的写法，包括繁体。太长时缩短，例如“切换地图”写成“地图”。四个汉字以内最清楚。
- 用户列出的第一个技能放在最大的主键上，除非用户指明了主技能。
- “其他默认”表示不用再问，没提到的键按游戏档案里的默认键位补齐。脚本会自动补。
- 用户把某个默认功能换到别的键后，原来的键只显示键名。
- 用户只给了技能、没给键：先用还空着的 RT、RB、X、Y，再用 LT+A/X/Y/RB/RT，并提醒用户在游戏里照着绑定。
- LT 或 LB 单独绑了技能后，再用它做组合键会先触发那个技能。脚本会提示，请转告用户。
- 一个角色或流派一份布局，布局名用主技能名或用户给的名字。

## 3. 用脚本生成

1. 把附录 A 保存为 `make_layout.py`。
2. 查每个技能，名称可以用任何语言：

   ```bash
   python3 make_layout.py find 碎骨 大地震擊 躍擊 威嚇
   ```

   每行会列出英文名、国际服繁体名、国服名、武器、标签和建议的操作方式。确认查到的就是用户说的技能，尤其是武器对不对得上。
3. 只改脚本开头的配置段。图标一栏写英文技能名；重名时写“图标名”。
4. 运行 `python3 make_layout.py`。它会检查按键、图标和重叠，生成 `poe2-布局名.json`，并打印键位对照表。
5. 把对照表和用户的原话逐条核对，再按第 10 节交付。

提示下载失败时，把 `SKILLS` 里的图标换成 `glyph:` 图标再运行一次。

不能运行 Python 时：复制附录 B，改布局名，再逐个改按键的 `outputs`、`label`、`icon`、`color` 和操作方式字段。增加按键时从第 5 节选一个空位置，删掉用不到的按键。

## 4. 操作方式

| 名称 | 用在哪里 | 字段 |
| --- | --- | --- |
| `aim` | 所有有方向的技能，包括普通攻击、近战打击、投射物、位移、图腾、诅咒和举盾。手指拖动时先不施放，停稳或松开后朝当时的方向施放；手指不松就一直按住，可以继续转向。点一下，或按住不动 0.5 秒，则不带方向施放 | `"trigger": "aim", "drag": "aim_right", "solo": true` |
| `tap` | 不需要方向的技能：战吼、光环、以自己为中心的新星、翻滚 | `"solo": true` |
| `toggle` | 要长时间按住的键。点一下按住，再点一下松开 | `"trigger": "toggle"` |
| `None` | 药剂、菜单等普通按键。组合键会自动加上 `solo` | 不写；组合键写 `"solo": true` |

有方向的技能不要写成 `"trigger": "hold", "drag": "aim_right"`：手指一碰就会朝旧的方向施放，来不及选方向。

`solo` 会让其他手指按住的技能先松开，这个键用完再接着按，避免两个技能的键混在一起。

## 5. 按键位置

```text
panel  spare1 spare2 spare3 spare8          top5 top4 top3 top2 top1
spare4 spare5 spare6 spare7 spare9                         top7 top6

                                                     out4  out5
                                              out3   in3   in4
   ┌─ 移动摇杆 ─┐                      out2   in2
   │  整块区域  │               far1  out1   in1    main
   └────────────┘                   flask1 flask2 dodge
```

- 技能依次放在 `main`、`in1`–`in4`、`out2`–`out5`、`out1`。`out1` 通常留给互动键，被技能占用时互动键改放 `far1`。
- `top3` 固定用来切换战斗页和菜单页，`panel` 固定用来打开布局面板，不要占用或删除。
- 药剂放 `flask1`、`flask2`，翻滚放 `dodge`，地图、回城、任务和背包放右上角，不常用的键放左上角。

坐标含义见第 9 节。所有位置都是圆形，直径同时写进 `w` 和 `h`：

| 位置 | `anchorX` | `anchorY` | `x` | `y` | 直径 |
| --- | --- | --- | --- | --- | --- |
| `main` | 1 | 1 | -0.24 | -0.23 | 0.25 |
| `in1` | 1 | 1 | -0.5393 | -0.2509 | 0.175 |
| `in2` | 1 | 1 | -0.4664 | -0.4268 | 0.175 |
| `in3` | 1 | 1 | -0.3024 | -0.5234 | 0.175 |
| `in4` | 1 | 1 | -0.1132 | -0.5019 | 0.175 |
| `out1` | 1 | 1 | -0.7147 | -0.2466 | 0.14 |
| `out2` | 1 | 1 | -0.6739 | -0.4232 | 0.14 |
| `out3` | 1 | 1 | -0.57 | -0.5717 | 0.14 |
| `out4` | 1 | 1 | -0.4179 | -0.6704 | 0.14 |
| `out5` | 1 | 1 | -0.24 | -0.705 | 0.14 |
| `far1` | 1 | 1 | -0.8796 | -0.2523 | 0.14 |
| `dodge` | 1 | 1 | -0.47 | -0.09 | 0.15 |
| `flask1` | 1 | 1 | -0.775 | -0.08 | 0.125 |
| `flask2` | 1 | 1 | -0.63 | -0.08 | 0.125 |
| `top1` | 1 | -1 | -0.085 | 0.085 | 0.12 |
| `top2` | 1 | -1 | -0.225 | 0.085 | 0.12 |
| `top3` | 1 | -1 | -0.365 | 0.085 | 0.12 |
| `top4` | 1 | -1 | -0.505 | 0.085 | 0.12 |
| `top5` | 1 | -1 | -0.645 | 0.085 | 0.12 |
| `top6` | 1 | -1 | -0.085 | 0.235 | 0.12 |
| `top7` | 1 | -1 | -0.225 | 0.235 | 0.12 |
| `panel` | -1 | -1 | 0.085 | 0.085 | 0.12 |
| `spare1` | -1 | -1 | 0.225 | 0.085 | 0.12 |
| `spare2` | -1 | -1 | 0.365 | 0.085 | 0.12 |
| `spare3` | -1 | -1 | 0.505 | 0.085 | 0.12 |
| `spare4` | -1 | -1 | 0.085 | 0.235 | 0.12 |
| `spare5` | -1 | -1 | 0.225 | 0.235 | 0.12 |
| `spare6` | -1 | -1 | 0.365 | 0.235 | 0.12 |
| `spare7` | -1 | -1 | 0.505 | 0.235 | 0.12 |
| `spare8` | -1 | -1 | 0.645 | 0.085 | 0.12 |
| `spare9` | -1 | -1 | 0.645 | 0.235 | 0.12 |

表里的位置互相错开，只有 `top7` 和 `out5` 不能同时用，`far1` 和移动摇杆的区域重叠是正常的，按键优先。

## 6. 图标和颜色

- **技能原图**：脚本会下载并写进文件。图标版权属于 Grinding Gear Games，生成的文件给用户自己用，不要上传到公开仓库。
- **内置图标**：写 `glyph:名称`。可用的名称在附录 A 的 `GLYPHS` 里，写错时应用只显示文字。常用的有 `sword-cross`（攻击）、`hammer`（锤）、`bow-arrow`（弓）、`magic-staff`（法杖）、`fire`、`snowflake`、`lightning-bolt`（火、冰、电）、`terrain`（震地）、`bullhorn`（战吼）、`shield`（防御）、`skull`（召唤或诅咒）、`chevron-double-right`（位移）。
- **用户自己的图片**：脚本里写 `file:图片路径`，PNG 和 WebP 都可以，建议用 256 像素以内的正方形。

没有原图时，用户也可以在应用里点“导入 POE2 技能图标”，再编辑按键换上。

颜色必须写成**有符号整数**，写成 `"#FFFFFF"` 或 `4294967295` 会导致整个文件导入失败。算法是 `0xRRGGBB - 0x1000000`：

| 用途 | 数值 |
| --- | --- |
| 白，默认 | `-1` |
| 绿，A 键 | `-8662694` |
| 红，B 键、翻滚、生命药剂 | `-1023395` |
| 蓝，X 键、魔力药剂 | `-10835472` |
| 黄，Y 键 | `-865972` |
| 金，地图和菜单类 | `-1525658` |
| 紫，切换页面 | `-5206800` |

技能键的颜色跟随它的最后一个键，例如 `LT+X` 用蓝色。

## 7. 游戏档案：流放之路 2

### 游戏名

布局会归到应用里的同一个游戏下。应用认得同一个游戏的中文名和英文名，写哪个都行，新建游戏时才会用文件里的名称：

| 应用界面 | 名称 | 脚本里的 `APP_LANGUAGE` |
| --- | --- | --- |
| 简体中文 | `流放之路 2` | `简体` |
| 繁体中文 | `流亡黯道 2` | `繁体` |
| 其他语言 | `Path of Exile 2` | `英文` |

按用户手机的语言选，不知道时用简体。

### 默认键位

| 键 | 功能 | 键 | 功能 |
| --- | --- | --- | --- |
| 左摇杆 | 移动 | ← | 生命药剂 |
| RB | 普通攻击 | → | 魔力药剂 |
| X、Y、RT | 技能 | ↓ | 地图 |
| A | 互动、拾取 | Menu | 菜单、背包 |
| B | 翻滚 | LT+A/X/Y/RB/RT | 第二组技能 |

LB、↑、L3、R3、View 没有可靠的默认功能，只显示键名。回城和切换武器没有默认键，用户提到时才加。

这张表综合了应用自带的预设和社区手柄攻略，不是官方资料，各家攻略对地图键的说法也不一致。请提醒用户以游戏里显示的键位为准。

### 技能名

用户可能用英文名、国际服繁体名、国服名或俗称。**国服和国际服的译名约七成不同**，例如 Boneshatter 在国际服叫“碎骨”，在国服叫“七伤破”，所以只做繁简转换会找不到或认错。脚本的 `find` 支持下面所有写法：

| 数据 | 来源 |
| --- | --- |
| 技能编号、标签、图标、英文和繁体名，以及韩、日、德、法、俄、西、葡、泰文名 | [RePoE](https://repoe-fork.github.io/poe2/)，从游戏文件提取 |
| 国服名、繁体名的简体写法、玩家俗称 | [poe2brain](https://github.com/lifan-builds/poe2brain) 的 `data/zh_localization.json.gz` 和 `data/zh_community_aliases.json`，其中国服名取自流亡编年史 |
| 有疑问时人工核对 | [流亡编年史](https://poe2db.tw/cn/Skill_Gems)，或 Path of Building 2 中文版 [PoeCharm2](https://github.com/Chuanhsing/PoeCharm2) 的 `Data/Translate` |

不能联网时，凭你的知识判断是哪个技能，并在回复里写出英文名让用户确认。

- “普通攻击”“一般攻击”“普攻”是武器自带的攻击。运行 `find PlayerDefault` 会列出各种武器的图标名，例如双手锤是 `TwoHandMaceDefaultSkill`。武器从其他技能的“武器”一栏推断；分不清单手还是双手时用双手，并告诉用户。
- 光环、捷、召唤物等常驻技能开启后不用再按，用户给了键才放。

### 操作方式

按技能标签从上往下判断，`find` 给出的建议就是这样得来的：

| 标签 | 操作方式 |
| --- | --- |
| travel、totem、curse、mark、grenade、trap | `aim` |
| warcry、herald、aura、banner | `tap` |
| nova | `tap` |
| 其他 | `aim` |

用户说了想怎么操作时，以用户的话为准。普通攻击用 `aim`。

## 8. 添加新游戏

没有档案的游戏也能生成，步骤是：

1. 弄清游戏的默认手柄键位：用户给的优先，其次查官方资料。查不到的键不要编，留空会只显示键名。
2. 在脚本的 `GAMES` 里加一项，再把 `GAME` 改成它的代号：

   ```python
   "elden": dict(
       names={"简体": "艾尔登法环"},
       keywords=["ELDEN RING", "艾尔登法环"],  # 电脑上应用名包含其中一个时，自动使用这个游戏的布局
       camera=True,  # 要用右摇杆转视角的 3D 游戏才写
       defaults={"Y": "互动", "B": "翻滚"},  # 键 → FUNCTIONS 里的功能名
   ),
   ```

3. 图标用 `glyph:` 或 `file:`。通用功能可以直接用 `FUNCTIONS` 里的名称，其他功能写成 `(名称, 图标)`，要指定位置时写 `(名称, 图标, 位置)`。
4. `aim` 靠右摇杆瞄准，适合俯视角动作游戏。第三人称和第一人称游戏里右摇杆是镜头，操作方式用 `None` 或 `toggle`。
5. 只支持键盘鼠标的游戏，按键写第 9 节的 `key:`、`mouse:` 代码，例如 `"key:51"`（Q）。应用的摇杆只能模拟手柄摇杆，移动要用四个设了 `"drag": "slide"` 的 W/A/S/D 按键，脚本不会生成，需要自己写。

要长期支持一个游戏，就仿照第 7 节补一份档案：各语言游戏名和关键词、默认键位及来源、技能名和图标的来源、操作方式的判断规则。加完后用一个真实例子试一次导入。

## 9. 文件格式

以代码为准：`app/src/main/java/com/limelight/touchlayout/` 下的 `LayoutStore.java`、`TouchLayout.java`、`TouchElement.java`、`Output.java`、`LayoutGeometry.java`。

```json
{
  "format": "moonlight-mobile-touch-layouts",
  "version": 2,
  "pictures": {"img:图片的 SHA-1": "图片的 Base64"},
  "pictureNames": {"img:图片的 SHA-1": "名称"},
  "games": [{"name": "流放之路 2", "keywords": [], "layouts": [{"name": "碎骨", "elements": []}]}]
}
```

`format` 必须原样写。`version` 写 `2`；写 `1` 或不写时，应用会把“按住”加“拖动瞄准”的按键改成 `aim`。没有图片时，`pictures` 和 `pictureNames` 写 `{}`。文件不能超过 32 MiB。不写的字段使用默认值，写错的枚举值也会变成默认值。

### 布局

| 字段 | 默认值 | 说明 |
| --- | --- | --- |
| `name` | | 布局名。重名时应用会自动加数字，不会覆盖旧布局 |
| `opacity` | `0.8` | 整体不透明度，0.05–1 |
| `haptics` | `true` | 振动 |
| `blockTouch` | `true` | 战斗页忽略按键之间的触摸 |
| `showLabels`、`showKeys` | `true` | 显示名称、显示键名 |
| `menuTouch` | `"tap"` | 菜单页触摸画面：`tap` 点击，`trackpad` 触控板，`keep` 沿用应用设置 |
| `elements` | `[]` | 控件，后面的画在上面 |

### 控件

| 字段 | 默认值 | 说明 |
| --- | --- | --- |
| `type` | `"button"` | `button` 或 `stick` |
| `page` | `"combat"` | `combat` 战斗页，`menu` 菜单页，`both` 两页都有 |
| `anchorX`、`anchorY` | `0` | 从哪条边算起：-1 左或上，0 中间，1 右或下 |
| `x`、`y` | `0` | 控件中心到那条边的距离，向右、向下为正。靠右、靠下的控件写负数 |
| `w`、`h` | `0.15` | 宽、高，0.05–1.6 |
| `label` | `""` | 名称 |
| `icon` | 无 | `glyph:名称`，或 `pictures` 里的 `img:…` |
| `iconScale` | `0` | 图标大小，0 为自动，最大 1.5 |
| `shape` | `"circle"` | `circle`、`round`、`square`、`none` |
| `color` | `-1` | 边框颜色，见第 6 节 |
| `opacity` | `1` | 和布局的不透明度相乘 |
| `outputs` | `[]` | 按键代码。写几个就同时按几个，应用会先按修饰键 |
| `trigger` | `"hold"` | `hold` 按住，`toggle` 开关，`release` 松手时按，`aim` 等拖出方向再按 |
| `aimWaitMs` | `500` | `aim`：按住不动多少毫秒后不带方向地按下，200–1500；`0` 为一直等到松手 |
| `drag` | `"none"` | `none`，`aim_right` 右摇杆瞄准，`aim_left` 左摇杆瞄准，`slide` 滑到相邻按键 |
| `chordDelayMs` | `30` | 组合键间隔，0–200 毫秒。游戏只认到后一个键时调大 |
| `solo` | `false` | 按下时暂停其他按住的技能 |
| `sensitivity` | `1` | 摇杆和瞄准的灵敏度，0.3–4 |
| `travel` | `0.13` | 推满需要拖动的距离，0.04–0.5 |
| `rightStick` | `false` | 摇杆：`true` 为右摇杆 |
| `floating` | `false` | 摇杆：手指落在区域里哪里，中心就在哪里 |
| `follow` | `true` | 摇杆：手指拖远时中心跟着移动 |
| `deadzone` | `0.08` | 摇杆：死区，0–0.6 |
| `doubleTap` | `[]` | 摇杆：双击时按的键 |

`x`、`y`、`w`、`h`、`travel` 的单位是屏幕短边的长度。屏幕比 16:10 更方时，单位是长边的 1/1.6。

不需要知道用户手机的分辨率。把画面当成宽 1.6、高 1，圆心就在 `((anchorX + 1) / 2 × 1.6 + x, (anchorY + 1) / 2 + y)`。两个圆形按键的圆心距离不小于直径之和的一半，在任何手机上都不会重叠。只用第 5 节的位置时不用算。

### 按键代码

不认识的代码会被忽略，按键按下去就没有反应，所以代码要逐个核对。

| 类别 | 代码 |
| --- | --- |
| 手柄 | `pad:` 加 `a b x y lb rb lt rt up down left right l3 r3 view menu guide touchpad share p1 p2 p3 p4` |
| 摇杆方向 | `pad:` 加 `ls_up ls_down ls_left ls_right rs_up rs_down rs_left rs_right` |
| 鼠标 | `mouse:left` `mouse:right` `mouse:middle` `mouse:x1` `mouse:x2` `wheel:up` `wheel:down` |
| 键盘 | `key:` 加小写十六进制的 Windows 虚拟键码，前面不补零：数字 `30`–`39`，字母 `41`–`5a`，F1–F12 `70`–`7b`，小键盘数字 `60`–`69` |
| 常用键 | Esc `1b`，Tab `9`，回车 `d`，空格 `20`，退格 `8`，Shift `a0`，Ctrl `a2`，Alt `a4`，Win `5b`，Caps `14`，左上右下 `25`–`28` |
| 其他键 | PgUp `21`，PgDn `22`，End `23`，Home `24`，PrtSc `2c`，Ins `2d`，Del `2e`，小键盘 `*` `6a`、`+` `6b`、`-` `6d`、`.` `6e`、`/` `6f` |
| 符号键 | `;` `ba`，`=` `bb`，`,` `bc`，`-` `bd`，`.` `be`，`/` `bf`，反引号 `c0`，`[` `db`，`\` `dc`，`]` `dd`，`'` `de` |
| 应用功能 | `app:menu_page` 切换战斗页和菜单页，`app:panel` 布局面板，`app:keyboard` 键盘，`app:game_menu` 串流菜单，`app:next_layout` 下一个布局，`app:hide` 隐藏布局（再点一下恢复），`app:peek` 按住时隐藏所有按键（松手恢复） |

## 10. 交付

### 交付前检查

- [ ] 用户给的每个键都在对照表里，没有写错或漏掉。
- [ ] 没提到的手柄键也都有按键，或在回复里说明没放。
- [ ] 查到的技能就是用户说的技能，英文名写在了回复里。
- [ ] JSON 能正常解析，`color` 都是有符号整数，按键没有重叠。
- [ ] 保留了布局面板按键（`app:panel`）和两个切换页面的按键（`app:menu_page`）。

### 回复用户

发送 `.json` 文件，不能发文件时给出完整 JSON，请用户存成 `.json` 文件。然后写明：

1. **键位对照表**：按键、功能、英文技能名、操作方式。
2. **你替用户决定的内容**：默认补齐的键、推断的武器、改短的名称、查不到的图标。
3. **导入方法**：
   1. 把文件传到手机。
   2. 打开应用的“设置 → 触控按键 → 触控布局 → 导入布局”，选择这个文件，会提示“已导入 1 个布局”。
   3. 开始串流，点左上角的齿轮，选择这个布局。以后会自动使用它。
4. **提醒**：布局不会改游戏设置，请在游戏里把键位绑成和对照表一样。位置、大小和名称都可以在应用里用“编辑布局”调整。

没有在真机上试过，就不要说测试过。

## 附录 A：生成脚本

```python
#!/usr/bin/env python3
"""生成 Moonlight Mobile 触控布局文件。需要 Python 3.8 以上，不用安装其他库。

查技能：python3 make_layout.py find 碎骨 躍擊
生成：  python3 make_layout.py
"""
import base64, gzip, hashlib, http.client, json, math, os, re, sys, urllib.parse, urllib.request

# ================= 每次只改这一段 =================
GAME = "poe2"
LAYOUT = "碎骨"  # 角色或流派的名称
APP_LANGUAGE = "简体"  # 应用的界面语言：简体、繁体或英文，决定文件里的游戏名
# 技能：(按键, 显示的名称, 图标, 操作方式)。按重要程度排序，第一个是中间的大键。图标建议写英文技能名。
SKILLS = [
    ("RT", "碎骨", "Boneshatter", "aim"),
    ("LT", "大地震擊", "Sunder", "aim"),
    ("Y", "躍擊", "Leap Slam", "aim"),
    ("RB", "威嚇", "Intimidate", "tap"),
    ("X", "一般攻击", "TwoHandMaceDefaultSkill", "aim"),
]
# 技能以外的键：FUNCTIONS 里的名称，或 (显示的名称, 图标)，后面还可以加位置名。没写的键自动按游戏默认补齐。
OTHERS = {
    "←": "生命药剂",
    "→": "魔力药剂",
    "LB+↑": "回城",
    "LB+↓": "地图",
    "LB+→": "任务",
}
# ==================================================

# 颜色写成 0xRRGGBB - 0x1000000，文件里要用有符号整数
WHITE, GREEN, RED, BLUE, YELLOW, GOLD, VIOLET = (rgb - 0x1000000 for rgb in (
    0xFFFFFF, 0x7BD15A, 0xF0625D, 0x5AA9F0, 0xF2C94C, 0xE8B866, 0xB08CF0))

KEYS = {"A": "pad:a", "B": "pad:b", "X": "pad:x", "Y": "pad:y", "LB": "pad:lb", "RB": "pad:rb",
        "LT": "pad:lt", "RT": "pad:rt", "↑": "pad:up", "↓": "pad:down", "←": "pad:left", "→": "pad:right",
        "L3": "pad:l3", "R3": "pad:r3", "View": "pad:view", "Menu": "pad:menu"}
KEY_COLORS = {"pad:a": GREEN, "pad:b": RED, "pad:x": BLUE, "pad:y": YELLOW}

MODES = {
    "aim": dict(trigger="aim", drag="aim_right", solo=True),  # 等拖出方向再施放，点一下则不带方向
    "tap": dict(trigger="hold", drag="none", solo=True),      # 按下立即施放，没有方向
    "toggle": dict(trigger="toggle"),                         # 点一下按住，再点一下松开
}


def arc(radius, degrees, size):
    """以主技能键为圆心的一圈，角度从正右方开始逆时针计算。"""
    angle = math.radians(degrees)
    return 1, 1, -0.24 + radius * math.cos(angle), -0.23 - radius * math.sin(angle), size


# 位置：(anchorX, anchorY, x, y, 直径)
SLOTS = {
    "main": (1, 1, -0.24, -0.23, 0.25),
    "in1": arc(0.30, 176, 0.175), "in2": arc(0.30, 139, 0.175),
    "in3": arc(0.30, 102, 0.175), "in4": arc(0.30, 65, 0.175),
    "out1": arc(0.475, 178, 0.14), "out2": arc(0.475, 156, 0.14), "out3": arc(0.475, 134, 0.14),
    "out4": arc(0.475, 112, 0.14), "out5": arc(0.475, 90, 0.14),
    "far1": arc(0.64, 178, 0.14),
    "dodge": (1, 1, -0.47, -0.09, 0.15),
    "flask1": (1, 1, -0.775, -0.08, 0.125), "flask2": (1, 1, -0.63, -0.08, 0.125),
    "top1": (1, -1, -0.085, 0.085, 0.12), "top2": (1, -1, -0.225, 0.085, 0.12),
    "top3": (1, -1, -0.365, 0.085, 0.12), "top4": (1, -1, -0.505, 0.085, 0.12),
    "top5": (1, -1, -0.645, 0.085, 0.12),
    "top6": (1, -1, -0.085, 0.235, 0.12), "top7": (1, -1, -0.225, 0.235, 0.12),
    "panel": (-1, -1, 0.085, 0.085, 0.12),
    "spare1": (-1, -1, 0.225, 0.085, 0.12), "spare2": (-1, -1, 0.365, 0.085, 0.12),
    "spare3": (-1, -1, 0.505, 0.085, 0.12), "spare4": (-1, -1, 0.085, 0.235, 0.12),
    "spare5": (-1, -1, 0.225, 0.235, 0.12), "spare6": (-1, -1, 0.365, 0.235, 0.12),
    "spare7": (-1, -1, 0.505, 0.235, 0.12), "spare8": (-1, -1, 0.645, 0.085, 0.12),
    "spare9": (-1, -1, 0.645, 0.235, 0.12),
}
SKILL_SLOTS = "main in1 in2 in3 in4 out2 out3 out4 out5 out1"  # out1 尽量留给互动键
TOP_SLOTS = "top1 top6 top7 top4 top5"
SPARE_SLOTS = " ".join(f"spare{i}" for i in range(1, 10))

# 常见功能：(显示的名称, 图标, 颜色, 优先位置, 操作方式)
FUNCTIONS = {
    "普通攻击": ("", "glyph:sword-cross", WHITE, SKILL_SLOTS, "aim"),
    "技能": ("", "", None, SKILL_SLOTS, "aim"),
    "互动": ("", "", GREEN, "out1 far1", None),
    "翻滚": ("", "glyph:run-fast", RED, "dodge", "tap"),
    "生命药剂": ("", "glyph:heart", RED, "flask1 flask2", None),
    "魔力药剂": ("", "glyph:water", BLUE, "flask2 flask1", None),
    "背包": ("", "glyph:bag-personal", GOLD, "top2", None),
    "地图": ("地图", "glyph:map", GOLD, TOP_SLOTS, None),
    "回城": ("回城", "glyph:home", GOLD, "top6 " + TOP_SLOTS, None),
    "任务": ("任务", "glyph:book-open-variant", GOLD, "top7 " + TOP_SLOTS, None),
    "切换武器": ("武器", "glyph:swap-horizontal-bold", GOLD, "top4 " + TOP_SLOTS, None),
}

# 游戏档案。defaults 是游戏自己的默认键位，没列出的键只显示键名。
# camera=True 会把右侧空白处变成右摇杆，给要转动视角的 3D 游戏用。
GAMES = {
    "poe2": dict(
        names={"简体": "流放之路 2", "繁体": "流亡黯道 2", "英文": "Path of Exile 2"},  # 和应用里的游戏名完全相同
        keywords=["Path of Exile 2", "PathOfExile2", "POE2", "POE 2", "流放之路2", "流放之路:降临", "流亡黯道2"],
        defaults={"RB": "普通攻击", "X": "技能", "Y": "技能", "RT": "技能", "A": "互动", "B": "翻滚",
                  "←": "生命药剂", "→": "魔力药剂", "↓": "地图", "Menu": "背包"},
        skill_icons=True,
    ),
}

# 内置图标，用的时候写 "glyph:名称"
GLYPHS = """
攻击 sword sword-cross axe-battle axe mace hammer spear knife-military knife bow-arrow arrow-projectile
    arrow-projectile-multiple magic-staff boomerang fencing karate arm-flex hand-back-right bullseye-arrow
    crosshairs target
元素 fire wall-fire meteor bomb nuke snowflake snowflake-variant snowflake-melt lightning-bolt weather-lightning
    flash water waves weather-tornado weather-windy weather-hail creation star-four-points star-shooting
    white-balance-sunny weather-night radioactive biohazard virus leaf sprout terrain diamond-stone
    hexagon-multiple auto-fix blur
防御 shield shield-sword shield-star shield-cross shield-half-full heart heart-plus heart-pulse flask
    flask-round-bottom bottle-tonic-plus bottle-tonic-skull bottle-tonic medical-bag hands-pray cross-celtic pillar
    candle torch campfire bell bullhorn flag-variant link-variant timer-sand infinity eye
召唤 skull skull-crossbones skull-scan ghost spider spider-web paw snake bat bird horse-variant ladybug crown
    wizard-hat account-group human-handsup
移动 run-fast run walk exit-run debug-step-over chevron-double-right chevron-triple-right chevron-triple-up feather
    arrow-all rotate-3d-variant arrow-up-bold arrow-down-bold arrow-left-bold arrow-right-bold
物品和菜单 map map-legend compass-rose bag-personal sack treasure-chest account door-open gate-open
    swap-horizontal-bold sync refresh menu cog book-open-variant keyboard mouse mouse-left-click mouse-right-click
    mouse-scroll-wheel mouse-move-up mouse-move-down cursor-default-click gesture-tap chat magnify-plus
    hand-pointing-up check-bold close-thick plus-thick minus-thick store hammer-wrench home
    microsoft-xbox-controller microsoft-xbox-controller-menu microsoft-xbox-controller-view star
"""

# 除 KEYS 以外的代码：手柄的其他键、摇杆方向、鼠标、滚轮、应用功能和键盘（Windows 虚拟键码）
CODES = set(KEYS.values()) | set(
    "pad:guide pad:touchpad pad:share pad:p1 pad:p2 pad:p3 pad:p4 pad:ls_up pad:ls_down pad:ls_left pad:ls_right "
    "pad:rs_up pad:rs_down pad:rs_left pad:rs_right mouse:left mouse:right mouse:middle mouse:x1 mouse:x2 wheel:up "
    "wheel:down app:menu_page app:panel app:keyboard app:game_menu app:next_layout app:hide app:peek".split()) | {
    f"key:{vk:x}" for vk in (0x08, 0x09, 0x0D, 0x14, 0x1B, *range(0x20, 0x29), 0x2C, 0x2D, 0x2E, *range(0x30, 0x3A),
                             *range(0x41, 0x5C), *range(0x60, 0x6C), *range(0x6D, 0x7C), 0xA0, 0xA2, 0xA4,
                             *range(0xBA, 0xC1), *range(0xDB, 0xDF))}


# ---------- POE2 技能数据（社区从游戏里提取的公开数据，和应用内的导入功能相同） ----------

DATA = ("https://repoe-fork.github.io/poe2/", "https://raw.githubusercontent.com/repoe-fork/poe2/master/data/")
ICONS = ("https://repoe-fork.github.io/poe2/", "https://art.pobredux.com/poe2/")
# 国服名、国际服繁体名的简体写法、玩家俗称，来自 https://github.com/lifan-builds/poe2brain
BRAIN = ("https://raw.githubusercontent.com/lifan-builds/poe2brain/main/data/",
         "https://raw.githubusercontent.com/lifan-builds/poe2brain/b55a3f8fc7fca81897fdbcee39c1c940ee8aece6/data/")
OTHER_LANGUAGES = "Korean Japanese German French Russian Spanish Portuguese Thai".split()


def download(sources, path):
    error = None
    for source in sources:
        try:
            request = urllib.request.Request(source + urllib.parse.quote(path),
                                             headers={"User-Agent": "Mozilla/5.0", "Accept-Encoding": "gzip"})
            with urllib.request.urlopen(request, timeout=20) as response:
                data = response.read()
            return gzip.decompress(data) if data[:2] == b"\x1f\x8b" else data
        except (OSError, EOFError, http.client.HTTPException) as e:
            error = e
    raise OSError(f"下载失败：{error}")


def plain(text):
    """去掉大小写、空格和标点，方便比较名称。"""
    return "".join(c for c in text.lower() if c.isalnum())


class Skills:
    """全部主动技能，第一次用到时下载。names 是用来显示的名称，terms 是可以用来查找的全部写法。"""
    items, offline, all_languages = {}, False, False

    @classmethod
    def load(cls):
        if cls.offline:
            raise OSError("下载不了技能数据")
        if not cls.items:
            try:
                english = json.loads(download(DATA, "skill_gems.json"))
            except (OSError, ValueError):
                cls.offline = True
                raise
            for key, gem in english.items():
                name = cls.name_of(gem)
                path = (gem.get("icon_dds_file") or "").strip()
                if name and path and gem.get("gem_type") != "support" and not name.startswith("[DNT"):
                    icon = path.rsplit("/", 1)[-1][:-4]
                    cls.items[key] = dict(names={"英文": name}, path=path[:-4] + ".webp", icon=icon,
                                          terms={plain(name), plain(icon), plain(key.rsplit("/", 1)[-1])},
                                          weapons=gem.get("crafting_types") or [], tags=gem.get("tags") or [])
            cls.add_language("繁体", "Traditional Chinese")
            cls.add_simplified()
        return cls.items.values()

    @staticmethod
    def name_of(gem):
        return " ".join(((gem.get("base_item") or {}).get("display_name") or "").split())

    @staticmethod
    def add_name(skill, language, name):
        skill["names"].setdefault(language, name)
        skill["terms"].add(plain(name))

    @classmethod
    def add_language(cls, language, folder):
        try:
            for key, gem in json.loads(download(DATA, folder + "/skill_gems.json")).items():
                if key in cls.items and cls.name_of(gem):
                    cls.add_name(cls.items[key], language, cls.name_of(gem))
        except (OSError, ValueError) as e:
            print(f"注意：查不了{language}技能名（{e}）")

    @classmethod
    def add_simplified(cls):
        by_name = {}
        for skill in cls.items.values():
            by_name.setdefault(skill["names"]["英文"], []).append(skill)
        try:
            table = json.loads(download(BRAIN, "zh_localization.json.gz"))["entity_aliases"]
            for kind, english, language, name in table:
                if kind == "skill" and language in ("zh-CN", "zh-TW-s"):
                    for skill in by_name.get(english, []):
                        cls.add_name(skill, "国服" if language == "zh-CN" else "繁体转简体", name)
            for slang, entry in json.loads(download(BRAIN, "zh_community_aliases.json")).items():
                for _, english in entry["entities"]:
                    for skill in by_name.get(english, []):
                        cls.add_name(skill, "俗称", slang)
        except (OSError, ValueError, KeyError, TypeError) as e:
            print(f"注意：查不了简体技能名（{e}）")

    @classmethod
    def search(cls, query):
        """先找完全相同的名称，再找包含它的。中文和英文里都没有时，再查其他语言。返回 (是否完全相同, 技能列表)。"""
        query = plain(query)
        while True:
            skills = cls.load()
            found = [skill for skill in skills if query in skill["terms"]]
            if found:
                return True, found
            found = [skill for skill in skills if query and any(query in term for term in skill["terms"])]
            if found or cls.all_languages:
                return False, found
            cls.all_languages = True
            for language in OTHER_LANGUAGES:
                cls.add_language(language, language)


def suggested_mode(tags):
    if {"travel", "totem", "curse", "mark", "grenade", "trap"} & set(tags):
        return "aim"
    if {"warcry", "herald", "aura", "banner"} & set(tags):
        return "tap"
    return "tap" if "nova" in tags else "aim"


def describe(skill):
    names = "｜".join(f"{language} {skill['names'][language]}" for language in ("英文", "繁体", "国服", "俗称")
                      if language in skill["names"])
    tags = " ".join(tag for tag in skill["tags"] if tag != "grants_active_skill")
    return (f'{names}｜图标名 {skill["icon"]}｜武器 {"/".join(skill["weapons"]) or "-"}'
            f'｜标签 {tags}｜建议 {suggested_mode(skill["tags"])}')


def find(queries):
    for query in queries:
        exact, found = Skills.search(query)
        print(f"【{query}】" + ("" if exact else "没有完全相同的名称，下面是包含它的：" if found else
                               "没找到，换一种写法或更短的词再试"))
        for skill in found[:25]:
            print("  " + describe(skill))
        if len(found) > 25:
            print(f"  还有 {len(found) - 25} 个，请用更长的词")


# ---------- 生成布局 ----------

elements, placed, pictures, picture_names, rows, warnings = [], [], {}, {}, [], []


def codes_of(keys):
    result = [KEYS.get(key.strip(), key.strip()) for key in keys.split("+")]
    unknown = [code for code in result if code not in CODES]
    if unknown:
        sys.exit(f"不认识的按键：{'、'.join(unknown)}（{keys}）")
    return result


def add_picture(data, name):
    code = "img:" + hashlib.sha1(data).hexdigest()
    pictures[code] = base64.b64encode(data).decode()
    picture_names[code] = name
    return code


def icon_of(icon, name):
    """"glyph:名称" 是内置图标，"file:路径" 是图片文件，其他当作技能名去查。"""
    if not icon:
        return None
    if icon.startswith("glyph:"):
        if icon[6:] not in GLYPHS.split():
            sys.exit(f"没有这个内置图标：{icon}")
        return icon
    if icon.startswith("file:"):
        with open(icon[5:], "rb") as file:
            return add_picture(file.read(), name)
    if not GAMES[GAME].get("skill_icons"):
        sys.exit(f"这个游戏没有技能图标数据，{name} 请用 glyph: 或 file: 图标")
    try:
        exact, found = Skills.search(icon)
        paths = {skill["path"] for skill in found}
        if not exact or len(paths) != 1:
            sys.exit("\n  ".join([f"图标“{icon}”" + ("对应多个技能，请改写图标名：" if exact else
                                                   "不是准确的技能名，先用 find 查：")]
                                 + [describe(skill) for skill in found[:10]]))
        return add_picture(download(ICONS, paths.pop()), name)
    except OSError as e:
        warnings.append(f"“{name}”没有图标，只显示名称（{e}）。可以换成 glyph: 图标")
        return None


def circle(slot):
    """在最窄的屏幕（宽 1.6、高 1）上的圆心和半径。其他屏幕上，按键之间只会离得更远。"""
    anchor_x, anchor_y, x, y, size = SLOTS[slot]
    return (anchor_x + 1) / 2 * 1.6 + x, (anchor_y + 1) / 2 + y, size / 2


def is_free(slot):
    x, y, r = circle(slot)
    return all(math.hypot(x - x2, y - y2) >= r + r2 for x2, y2, r2 in placed)


def add_element(slot, codes, **settings):
    anchor_x, anchor_y, x, y, size = SLOTS[slot] if isinstance(slot, str) else slot
    element = dict(anchorX=anchor_x, anchorY=anchor_y, x=round(x, 4), y=round(y, 4), w=size, h=size, outputs=codes)
    defaults = dict(label="", icon=None, color=WHITE, trigger="hold", drag="none", solo=False)
    element.update({key: value for key, value in settings.items() if value != defaults.get(key, "")})
    elements.append(element)


def add_button(keys, name, icon, color, slots, mode, note=""):
    codes = codes_of(keys)
    if mode and mode not in MODES:
        sys.exit(f"没有“{mode}”这种操作方式，可以用：{'、'.join(MODES)} 或 None")
    slots = (slots + " " + SPARE_SLOTS).split()
    unknown = [slot for slot in slots if slot not in SLOTS]
    if unknown:
        sys.exit(f"没有这个位置：{'、'.join(unknown)}")
    slot = next((slot for slot in slots if is_free(slot)), None)
    if slot is None:
        sys.exit(f"按键太多，{name or keys} 放不下了")
    placed.append(circle(slot))
    settings = MODES[mode] if mode else dict(solo=len(codes) > 1)
    add_element(slot, codes, label=name, icon=icon_of(icon, name),
                color=KEY_COLORS.get(codes[-1], WHITE) if color is None else color, **settings)
    rows.append(f"| {keys} | {name or note or '（只显示键名）'} | {slot} | {mode or '-'} | {icon or '-'} |")


def add_function(keys, function, note=""):
    if isinstance(function, str):
        if function not in FUNCTIONS:
            sys.exit(f"没有“{function}”这个功能，可以用：{'、'.join(FUNCTIONS)}，或写成 (名称, 图标)")
        name, icon, color, slots, mode = FUNCTIONS[function]
        add_button(keys, name, icon, color, slots, mode, note or function)
    else:
        name, icon, *slots = function
        add_button(keys, name, icon, GOLD, " ".join(slots) or TOP_SLOTS, None)


def build():
    if GAME not in GAMES:
        sys.exit(f"没有游戏档案：{GAME}")
    used = {}
    for keys, name in [(skill[0], skill[1]) for skill in SKILLS] + list(OTHERS.items()):
        chord = frozenset(codes_of(keys))
        if chord in used:
            sys.exit(f"{keys} 同时给了“{used[chord]}”和“{name}”，请先问用户")
        used[chord] = name
    for chord in used:  # 组合键会先按下 LT/LB，其次是 RT/RB
        first = min(chord, key=lambda code: (code not in ("pad:lt", "pad:lb"), code not in ("pad:rt", "pad:rb")))
        if len(chord) > 1 and frozenset([first]) in used:
            warnings.append(f"用“{used[chord]}”的组合键时，会先触发单独绑在同一个键上的“{used[frozenset([first])]}”")

    # 固定的部分：移动摇杆、布局面板、战斗页和菜单页的切换、菜单页的键盘键
    elements.append(dict(type="stick", anchorX=-1, anchorY=1, x=0.42, y=-0.38, w=0.84, h=0.72,
                         floating=True, sensitivity=1.6))
    if GAMES[GAME].get("camera"):
        elements.append(dict(type="stick", rightStick=True, anchorX=1, anchorY=0, x=-0.5, y=-0.15, w=0.8, h=0.7,
                             floating=True))
    add_element("panel", ["app:panel"], icon="glyph:cog", opacity=0.6, page="both")
    add_element("top3", ["app:menu_page"], label="菜单", icon="glyph:gesture-tap", color=VIOLET)
    add_element("top3", ["app:menu_page"], label="战斗", icon="glyph:sword-cross", color=VIOLET, page="menu")
    for i, code in enumerate(["key:1b", "key:a2", "key:a0", "key:a4", "wheel:up", "wheel:down"]):
        add_element((-1, 1, 0.085, -0.765 + i * 0.135, 0.12), [code], page="menu")
    placed.extend([circle("panel"), circle("top3")])

    for keys, name, icon, mode in SKILLS:
        add_button(keys, name, icon, None, SKILL_SLOTS, mode)
    for keys, function in OTHERS.items():
        add_function(keys, function)

    # 没提到的键：先放有默认功能的，再放只显示键名的。已经换到别处的功能不重复放。
    defaults = GAMES[GAME]["defaults"]
    free = [key for key in "RB RT X Y A B ← → Menu View L3 R3 LB ↑ ↓ LT".split() if frozenset([KEYS[key]]) not in used]
    kept = [key for key in free if key in defaults and (defaults[key] == "技能" or defaults[key] not in OTHERS.values())]
    for key in kept:
        add_function(key, defaults[key], defaults[key] + "（默认）")
    for key in free:
        if key not in kept:
            icon = {"View": "glyph:microsoft-xbox-controller-view", "Menu": "glyph:microsoft-xbox-controller-menu"}
            add_button(key, "", icon.get(key), WHITE, SPARE_SLOTS, None)

    game = GAMES[GAME]
    game_name = game["names"].get(APP_LANGUAGE) or next(iter(game["names"].values()))
    head = json.dumps(dict(format="moonlight-mobile-touch-layouts", version=2, pictures=pictures,
                           pictureNames=picture_names), ensure_ascii=False)
    content = ",\n".join("        " + json.dumps(element, ensure_ascii=False) for element in elements)
    text = (head[:-1] + ',\n  "games": [{"name": ' + json.dumps(game_name, ensure_ascii=False)
            + ', "keywords": ' + json.dumps(game["keywords"], ensure_ascii=False)
            + ',\n    "layouts": [{"name": ' + json.dumps(LAYOUT, ensure_ascii=False)
            + ',\n      "elements": [\n' + content + "\n      ]}]}]}\n")
    json.loads(text)
    file_name = re.sub(r'[\\/:*?"<>|]', "_", f"{GAME}-{LAYOUT}.json")
    with open(file_name, "w", encoding="utf-8") as file:
        file.write(text)

    print("| 按键 | 功能 | 位置 | 操作方式 | 图标 |\n| --- | --- | --- | --- | --- |")
    print("\n".join(rows))
    for warning in warnings:
        print("注意：" + warning)
    print(f"已生成 {os.path.abspath(file_name)}")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    if sys.argv[1:2] == ["find"]:
        try:
            find(sys.argv[2:])
        except (OSError, ValueError) as e:
            sys.exit(f"{e}。这里连不上网络时，技能图标请改用 glyph: 内置图标")
    else:
        build()
```

## 附录 B：完整示例

这是开头那个例子的完整结果，技能用内置图标。不能运行 Python 时以它为底稿。

```json
{"format": "moonlight-mobile-touch-layouts", "version": 2, "pictures": {}, "pictureNames": {},
  "games": [{"name": "流放之路 2", "keywords": ["Path of Exile 2", "PathOfExile2", "POE2", "POE 2", "流放之路2", "流放之路:降临", "流亡黯道2"],
    "layouts": [{"name": "碎骨",
      "elements": [
        {"type": "stick", "anchorX": -1, "anchorY": 1, "x": 0.42, "y": -0.38, "w": 0.84, "h": 0.72, "floating": true, "sensitivity": 1.6},
        {"anchorX": -1, "anchorY": -1, "x": 0.085, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["app:panel"], "icon": "glyph:cog", "opacity": 0.6, "page": "both"},
        {"anchorX": 1, "anchorY": -1, "x": -0.365, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["app:menu_page"], "label": "菜单", "icon": "glyph:gesture-tap", "color": -5206800},
        {"anchorX": 1, "anchorY": -1, "x": -0.365, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["app:menu_page"], "label": "战斗", "icon": "glyph:sword-cross", "color": -5206800, "page": "menu"},
        {"anchorX": -1, "anchorY": 1, "x": 0.085, "y": -0.765, "w": 0.12, "h": 0.12, "outputs": ["key:1b"], "page": "menu"},
        {"anchorX": -1, "anchorY": 1, "x": 0.085, "y": -0.63, "w": 0.12, "h": 0.12, "outputs": ["key:a2"], "page": "menu"},
        {"anchorX": -1, "anchorY": 1, "x": 0.085, "y": -0.495, "w": 0.12, "h": 0.12, "outputs": ["key:a0"], "page": "menu"},
        {"anchorX": -1, "anchorY": 1, "x": 0.085, "y": -0.36, "w": 0.12, "h": 0.12, "outputs": ["key:a4"], "page": "menu"},
        {"anchorX": -1, "anchorY": 1, "x": 0.085, "y": -0.225, "w": 0.12, "h": 0.12, "outputs": ["wheel:up"], "page": "menu"},
        {"anchorX": -1, "anchorY": 1, "x": 0.085, "y": -0.09, "w": 0.12, "h": 0.12, "outputs": ["wheel:down"], "page": "menu"},
        {"anchorX": 1, "anchorY": 1, "x": -0.24, "y": -0.23, "w": 0.25, "h": 0.25, "outputs": ["pad:rt"], "label": "碎骨", "icon": "glyph:hammer", "trigger": "aim", "drag": "aim_right", "solo": true},
        {"anchorX": 1, "anchorY": 1, "x": -0.5393, "y": -0.2509, "w": 0.175, "h": 0.175, "outputs": ["pad:lt"], "label": "大地震擊", "icon": "glyph:terrain", "trigger": "aim", "drag": "aim_right", "solo": true},
        {"anchorX": 1, "anchorY": 1, "x": -0.4664, "y": -0.4268, "w": 0.175, "h": 0.175, "outputs": ["pad:y"], "label": "躍擊", "icon": "glyph:chevron-double-right", "color": -865972, "trigger": "aim", "drag": "aim_right", "solo": true},
        {"anchorX": 1, "anchorY": 1, "x": -0.3024, "y": -0.5234, "w": 0.175, "h": 0.175, "outputs": ["pad:rb"], "label": "威嚇", "icon": "glyph:bullhorn", "solo": true},
        {"anchorX": 1, "anchorY": 1, "x": -0.1132, "y": -0.5019, "w": 0.175, "h": 0.175, "outputs": ["pad:x"], "label": "一般攻击", "icon": "glyph:sword-cross", "color": -10835472, "trigger": "aim", "drag": "aim_right", "solo": true},
        {"anchorX": 1, "anchorY": 1, "x": -0.775, "y": -0.08, "w": 0.125, "h": 0.125, "outputs": ["pad:left"], "icon": "glyph:heart", "color": -1023395},
        {"anchorX": 1, "anchorY": 1, "x": -0.63, "y": -0.08, "w": 0.125, "h": 0.125, "outputs": ["pad:right"], "icon": "glyph:water", "color": -10835472},
        {"anchorX": 1, "anchorY": -1, "x": -0.085, "y": 0.235, "w": 0.12, "h": 0.12, "outputs": ["pad:lb", "pad:up"], "label": "回城", "icon": "glyph:home", "color": -1525658, "solo": true},
        {"anchorX": 1, "anchorY": -1, "x": -0.085, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["pad:lb", "pad:down"], "label": "地图", "icon": "glyph:map", "color": -1525658, "solo": true},
        {"anchorX": 1, "anchorY": -1, "x": -0.225, "y": 0.235, "w": 0.12, "h": 0.12, "outputs": ["pad:lb", "pad:right"], "label": "任务", "icon": "glyph:book-open-variant", "color": -1525658, "solo": true},
        {"anchorX": 1, "anchorY": 1, "x": -0.7147, "y": -0.2466, "w": 0.14, "h": 0.14, "outputs": ["pad:a"], "color": -8662694},
        {"anchorX": 1, "anchorY": 1, "x": -0.47, "y": -0.09, "w": 0.15, "h": 0.15, "outputs": ["pad:b"], "icon": "glyph:run-fast", "color": -1023395, "solo": true},
        {"anchorX": 1, "anchorY": -1, "x": -0.225, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["pad:menu"], "icon": "glyph:bag-personal", "color": -1525658},
        {"anchorX": -1, "anchorY": -1, "x": 0.225, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["pad:view"], "icon": "glyph:microsoft-xbox-controller-view"},
        {"anchorX": -1, "anchorY": -1, "x": 0.365, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["pad:l3"]},
        {"anchorX": -1, "anchorY": -1, "x": 0.505, "y": 0.085, "w": 0.12, "h": 0.12, "outputs": ["pad:r3"]},
        {"anchorX": -1, "anchorY": -1, "x": 0.085, "y": 0.235, "w": 0.12, "h": 0.12, "outputs": ["pad:lb"]},
        {"anchorX": -1, "anchorY": -1, "x": 0.225, "y": 0.235, "w": 0.12, "h": 0.12, "outputs": ["pad:up"]},
        {"anchorX": -1, "anchorY": -1, "x": 0.365, "y": 0.235, "w": 0.12, "h": 0.12, "outputs": ["pad:down"]}
      ]}]}]}
```
