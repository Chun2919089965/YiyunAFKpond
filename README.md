# 🌊 YiyunAFKpond

**轻量 · 高性能 · 好上手的挂机池插件**

为 Minecraft 服务器打造的挂机奖励系统 —— 玩家走进指定区域即可自动获得经验、金币、点券、物品等奖励，零操作、零负担。

***

## ✨ 特性一览

| | YiyunAFKpond |
| --- | --- |
| 区域创建 | 🪄 **选区工具**，左键右键框定区域，一条命令创建 |
| 奖励类型 | 🎁 **经验 + 金币 + 点券 + 物品 + 自定义命令**，各自独立的间隔与每日上限 |
| 公平计时 | ⏱️ 玩家需要在池内**连续待满间隔**才发奖，临时蹭进来拿不到整份奖励 |
| 提示不刷屏 | 💬 同一秒的多种奖励**合并成一行**显示在动作栏，聊天栏只留重要消息 |
| 家具/座椅 | 🪑 坐椅子、骑乘时使用放宽判定，**不会被误判离开**；离开后 2 秒内回来不提示、计时不中断 |
| 界面 | 📊 BossBar（分开或合并，自动按本池/全服中先到的上限显示进度，没有上限时显示发放倒计时）、动作栏、标题、音效，全部可配置 |
| 配置 | 🧾 分层清晰的 YAML，`5-20`、`30s` 这样的直观写法，配错会在控制台**指出具体位置** |
| 文字 | 🎨 所有提示都在 messages.yml，支持 MiniMessage 渐变/点击/悬停，**改一处配色全局生效** |
| 存储 | 💾 YAML / SQLite / MySQL（兼容 MariaDB），全部读写在独立线程排队执行，不卡主线程 |
| Folia | ✅ 原生支持，奖励和界面都在玩家所在区域线程上处理 |
| 热重载 | 🔥 config / ponds / messages 三个文件保存即生效 |
| 升级 | ♻️ 1.0.x 的配置**自动升级**到新格式，旧文件自动备份 |

***

## 🚀 快速开始

### 环境要求

- Paper 1.20+（或 Folia）
- Java 21+

### 可选依赖

| 插件 | 用途 |
| --- | --- |
| [Vault](https://www.spigotmc.org/resources/vault.34315/) + 任意经济插件 | 金币奖励 |
| [PlayerPoints](https://www.spigotmc.org/resources/playerpoints.80745/) | 点券奖励 |
| [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) | 变量 |

### 安装

1. 把 `YiyunAFKpond-1.1.1.jar` 放进 `plugins/`
2. 重启服务器
3. 从 1.0.x 升级的服主无需手动改配置：首次启动会自动转换为新格式，原文件备份为 `*.v1.bak`

### 30 秒创建挂机池

```
/yafk wand                      ← 领取选区工具（烈焰棒）
左键点方块                       ← 设置第一个角
右键点对角的方块                  ← 设置对角，聊天栏会出现 [创建挂机池] 按钮
/yafk create vip VIP挂机池       ← 创建完成
/yafk info vip                  ← 查看详情，面板上可以直接点击传送、显示边界、修改设置
```

> 池 ID 只能使用**小写字母、数字、下划线和连字符**（最长 64 个字符）。

***

## 📋 命令

> 主命令 `/yiyunafkpond`，别名 `/yafkpond`、`/yafk`。输入 `/yafk help` 查看分组帮助，点击命令即可填入输入框。

### 玩家

| 命令 | 说明 | 权限 |
| --- | --- | --- |
| `/yafk me` | 查看自己当前所在的池、下次奖励倒计时、今日收益和累计数据 | `yiyunafkpond.use`（默认所有人） |
| `/yafk help` | 帮助 | `yiyunafkpond.user`（默认所有人） |

### 挂机池管理

| 命令 | 说明 | 权限 |
| --- | --- | --- |
| `/yafk wand` | 领取选区工具 | `yiyunafkpond.admin.select` |
| `/yafk selection clear` | 清除选区 | `yiyunafkpond.admin.select` |
| `/yafk create <池ID> [名称]` | 用当前选区创建挂机池 | `yiyunafkpond.admin.create` |
| `/yafk list` | 列出全部挂机池（可点击查看详情） | `yiyunafkpond.admin.list` |
| `/yafk info <池ID>` | 详情面板 | `yiyunafkpond.admin.info` |
| `/yafk show [池ID]` | 用粒子显示池的边界 10 秒 | `yiyunafkpond.admin.info` |
| `/yafk set <池ID> <设置项> <值>` | 修改设置（见下表，按 Tab 有提示） | `yiyunafkpond.admin.edit` |
| `/yafk toggle <池ID>` | 启用 / 停用 | `yiyunafkpond.admin.toggle` |
| `/yafk tp <池ID>` | 传送到池中心 | `yiyunafkpond.admin.tp` |
| `/yafk remove <池ID>` | 删除（需要点击确认） | `yiyunafkpond.admin.delete` |

### 奖励

| 命令 | 说明 | 权限 |
| --- | --- | --- |
| `/yafk item add <池ID> <奖励ID> <权重> [数量]` | 把主手物品（含附魔、名称、Lore 等）加入奖励，数量可写 `1-3` | `yiyunafkpond.admin.item` |
| `/yafk item remove <池ID> <奖励ID>` | 删除一条物品奖励 | `yiyunafkpond.admin.item` |
| `/yafk item list <池ID>` | 查看物品奖励和实际概率 | `yiyunafkpond.admin.item` |
| `/yafk item test <池ID> [玩家]` | 立即抽一次（不计入每日次数） | `yiyunafkpond.admin.item` |

### 玩家数据与系统

| 命令 | 说明 | 权限 |
| --- | --- | --- |
| `/yafk stats` | 全服统计（包含离线玩家） | `yiyunafkpond.admin.stats` |
| `/yafk stats pool <池ID>` | 单个池的在线情况 | `yiyunafkpond.admin.stats` |
| `/yafk player info <玩家>` | 查看玩家数据（支持离线玩家） | `yiyunafkpond.admin.player` |
| `/yafk player reset <玩家> [all\|daily\|pond <池ID>]` | 重置玩家数据 | `yiyunafkpond.admin.player` |
| `/yafk player set <玩家> pond <池ID> <exp\|money\|points> <值>` | 修改玩家今日数据 | `yiyunafkpond.admin.player` |
| `/yafk player list [afk]` | 在线玩家 | `yiyunafkpond.admin.player` |
| `/yafk reload` | 重新加载全部配置 | `yiyunafkpond.admin.reload` |
| `/yafk debug` | 开关调试日志 | `yiyunafkpond.admin.debug` |
| `/yafk perf` | 运行状态 | `yiyunafkpond.performance` |

### `/yafk set` 设置项

设置项名称和 ponds.yml 里的写法一一对应。1.0.x 的旧名称（如 `expRandomMin`、`moneyInterval`）仍然可用。

| 设置项 | 示例 | 说明 |
| --- | --- | --- |
| `name` | `VIP挂机池` | 显示名称，支持颜色 |
| `enabled` | `true` | 启用 / 停用 |
| `permission` | `yiyunafkpond.pool.vip` / `none` | 进入权限 |
| `region` | `selection` | 用当前选区替换区域 |
| `teleport-entry` | `here` / `100 64 200` / `none` | 传送入口（redirect 模式使用） |
| `exp.amount` | `5-20` / `10` | 每次数量：范围随机或固定值 |
| `exp.every` | `30s` / `2m` | 发放间隔 |
| `exp.daily-limit` | `2000` | 每人每天在此池的上限，0 = 不限 |
| `exp.multiplier` | `1.5` | 倍率 |
| `exp.mending` | `true` | 是否优先修复带经验修补的装备 |
| `exp.enabled` | `false` | 开关 |
| `money.*` / `points.*` | 同上 | 金币、点券（没有 mending） |
| `items.enabled` / `items.every` / `items.rolls` | `true` / `1m` / `2` | 物品奖励开关、间隔、每次抽几次 |
| `items.chance` / `items.daily-limit` / `items.when-full` | `25%` / `20` / `skip` 或 `drop` | 概率、每日次数、背包满时的处理 |
| `commands.add` / `commands.remove` / `commands.clear` | `give {player} diamond 1` / `1` | 管理命令奖励 |
| `commands.every` / `commands.enabled` | `2m` / `true` | 命令奖励间隔、开关 |
| `message.<名称>` | `&a欢迎！` / `reset` | 只对这个池生效的提示文字；`reset` 恢复默认 |

***

## ⚙️ 配置文件

### ponds.yml（挂机池）

```yaml
ponds:
  vip:
    name: "VIP挂机池"
    enabled: true
    region:
      world: world
      min: "100, 60, 100"
      max: "120, 75, 120"
    permission: yiyunafkpond.pool.vip   # 不写 = 所有人可进
    rewards:                            # 不写某一项 = 不发这种奖励
      exp:
        every: 5s                       # 支持 30s / 2m / 1h30m
        amount: 5-20                    # 一个数 = 固定值，5-20 = 随机
        daily-limit: 2000               # 0 = 不限
      money:
        every: 30s
        amount: 5-15
        multiplier: 2                   # 可选，倍率
      items:
        every: 1m
        rolls: 1
        chance: 25%
        daily-limit: 20
        when-full: skip                 # skip = 不发 / drop = 掉在脚下
        list:
          bread: { weight: 70, amount: 1-3, material: BREAD }
      commands:
        every: 2m
        run:
          - "give {player} diamond 1"
    messages:                           # 可选，只对这个池生效
      enter: "&a欢迎来到 VIP 池！"
```

插件自己保存 ponds.yml 时**只写需要的项、保留你写的注释**；写错的值会在控制台提示具体位置并使用默认值，YAML 语法错误时插件不会覆盖你的文件。

### config.yml（主配置，节选）

```yaml
presence:
  check-interval: 1        # 位置校正间隔（秒）
  seat-tolerance: 1.0      # 坐椅子/骑乘时向上放宽的格数
  leave-grace: 2s          # 离开后多久内回来不提示、不重置计时

daily-reset:
  time: "00:00"            # 每天几点开始新的一天

server-daily-limit:        # 一个玩家在所有池加起来每天最多获得多少
  exp: 0                   # 0 = 不限
  money: 100000            # 数字 = 上限
  points: off              # off = 全服不发这种奖励

display:
  notify:
    rewards: actionbar     # chat / actionbar / off
    enter-leave: chat
    limits: chat
  sounds:
    enter: "block.note_block.chime:0.6:1.4"
  bossbar:
    mode: separate         # separate / combined
    hide-when-unlimited: false  # 没有上限时显示距离下次发放的进度

security:
  teleport-intercept:
    mode: restricted       # restricted / all / redirect / off
```

完整说明见插件生成的 `config.yml`，每一项都有中文注释。新版本增加的配置项会自动补进你的文件。

### messages.yml（提示文字）

- 所有提示文字都在这里，包括管理命令的输出
- 支持 [MiniMessage](https://docs.advntr.dev/minimessage/format.html)（渐变、点击、悬停）和传统 `&a`、`&#87CEEB` 写法
- `palette` 里定义了 `<primary>`、`<success>`、`<error>` 等颜色变量，改这里就能统一调整整个插件的配色

***

## 🔌 PlaceholderAPI 变量

> 标识符：`yap`

| 变量 | 说明 |
| --- | --- |
| `%yap_afk%` | 是否在挂机 |
| `%yap_current_pond%` / `%yap_current_pond_id%` | 当前挂机池名称 / ID |
| `%yap_next_reward%` | 距离下次奖励的秒数 |
| `%yap_next_exp%` / `%yap_next_money%` / `%yap_next_point%` | 各类奖励倒计时（秒） |
| `%yap_today_xp%` / `%yap_today_money%` / `%yap_today_point%` | 今日收益 |
| `%yap_total_afk_time%` | 累计挂机时间（秒） |
| `%yap_total_xp%` / `%yap_total_money%` / `%yap_total_point%` | 累计收益 |
| `%yap_pool_count%` | 挂机池数量 |
| `%yap_afk_players%` | 当前正在挂机的人数 |
| `%yap_pond_<池ID或current>_<属性>%` | 池属性：`name`、`enabled`、`online`、`today-xp`、`today-money`、`today-point`、`xp-max`、`money-max`、`point-max`、`xp-rate`、`money-rate`、`point-rate` |

***

## 📜 权限

| 权限 | 说明 | 默认 |
| --- | --- | --- |
| `yiyunafkpond.use` | 基础命令（`/yafk me`） | 所有人 |
| `yiyunafkpond.user` | 查看帮助 | 所有人 |
| `yiyunafkpond.admin` | 全部管理权限 | OP |
| `yiyunafkpond.admin.<create\|edit\|delete\|list\|info\|select\|reload\|toggle\|tp\|player\|stats\|reset\|debug\|item>` | 各项管理权限 | OP |
| `yiyunafkpond.pool.<池ID>` / `yiyunafkpond.pool.*` | 进入指定池 / 所有池（开启 `require-pool-permission` 或池设置了权限时需要） | OP |
| `yiyunafkpond.bypass.teleport` | 不受传送拦截 | OP |
| `yiyunafkpond.bypass.ip` | 不受同 IP 限制 | OP |
| `yiyunafkpond.reward.<money\|point\|item\|commands>` | 获得对应奖励 | 所有人 |
| `yiyunafkpond.performance` | `/yafk perf` | OP |

***

## 🧩 开发者 API

📖 见 [API_REFERENCE.md](API_REFERENCE.md)。1.0.x 的 API 全部保持兼容。

***

## 🏗️ 技术架构

```
YiyunAFKpond
├── pond/          挂机池（区域判定、配置读写、选区工具）
├── reward/        奖励（每秒计时器、物品抽取）
├── listeners/     进出池状态机（移动、传送、骑乘、位置校正）
├── ui/            BossBar / 动作栏 / 标题 / 音效
├── data/          玩家数据（YAML / SQLite / MySQL，独立存储线程）
├── config/        配置加载、自动升级、热重载、提示文字
├── security/      进入权限、传送拦截、同 IP 限制
├── scheduler/     FoliaLib 调度适配
├── commands/      命令
└── api/           开发者 API
```

- 区域查询按世界分组，只遍历玩家所在世界的挂机池
- 玩家数据只缓存在线玩家，进服时在异步登录阶段预读，退出时异步保存
- 数据变化只做标记，每 10 秒批量写入；每个玩家的数据库写入在一个事务里完成

***

## 📞 联系我们

- **作者**: CHL_chun
- **GitHub**: [CHL_chun](https://github.com/Chun2919089965)
- **QQ**: 2919089965
- **插件交流Q群**: 1093090518

***

**YiyunAFKpond** © [CHL_chun](https://github.com/Chun2919089965) · 让挂机也成为一种享受 🌊
