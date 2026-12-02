# 更新日志

本项目的重要更新均记录在此文件中。

## [1.1.0] - 2026-12-02

全面修复、优化和完善。**从 1.0.x 升级无需手动改配置**：首次启动会自动把 config.yml / ponds.yml / messages.yml 转换为新格式，原文件备份为 `*.v1.bak`；改过的文字会保留，没改过的换成新版默认文字。

### 修复

- **坐椅子、骑乘时被判定离开挂机池**：坐下后人物坐标比站立时低，落到池子最底层以下就会被判出池。现在骑乘时竖直方向放宽 1 格（`presence.seat-tolerance`），并把座位实体本身的位置也算进去；站起来时的小范围传送不再被当成"从池外传送进池"；默认放行列表加入 `DISMOUNT`（下坐骑）。
- **`reset.time` 不是 00:00 时每天重置两次**（零点一次、配置时间一次），导致每天能拿到约两倍上限。现在统一按"统计日"计算：玩家数据跨日判断、数据库日期、定时重置使用同一套规则；定时器改为每 30 秒检查一次，不再因服务器卡顿而漂移。
- **数据库并发写入**：所有磁盘/数据库操作改为在一个专用存储线程上排队执行；单连接模式下不会再有两个线程同时使用同一个连接；每个玩家的四张表在同一个事务里写完。
- **主线程卡顿**：玩家进服时在异步登录阶段预读数据，退出时异步保存；启动时不再把所有玩家的数据读进内存。
- **Folia**：经验、金币、点券、命令奖励和挂机计时改为在玩家所在区域线程上处理，控制台命令在全局线程执行。
- 世界未加载的挂机池在插件保存 ponds.yml 时被删除；现在会保留，世界加载后自动生效。
- ponds.yml 有语法错误时会被插件的下一次保存覆盖成空文件；现在会保留原文件并在控制台指出错误行。
- 每次修改设置、重载配置时池内玩家都会立刻白拿一轮奖励。
- `pointRate` 设为 0 时仍然发放 1 点券。
- 文档中的 `yiyunafkpond.reward.money` / `yiyunafkpond.reward.point` 权限没有实际生效。
- `/yafk player reset <玩家>` 提示"已删除所有数据"但实际并未删除。
- `/yafk stats` 全服统计只统计了内存中的玩家；现在从存储汇总，包含离线玩家。
- MySQL 写入语法不兼容 MariaDB。
- 玩家数据文件改为先写临时文件再替换，崩服时不会写坏。
- 有绕过权限的玩家在 restricted 模式下每次传送进池都会收到"已绕过"提示。

### 新的挂机体验

- 奖励按"玩家在池内**连续待满间隔**"发放，每个玩家各自计时，临发奖时才进池拿不到整份奖励。
- 离开挂机池后 2 秒内回来（`presence.leave-grace`），不提示离开/进入，奖励计时也不清零。
- 同一秒获得的多种奖励**合并成一行**，默认显示在动作栏；聊天栏只保留进出池、达到上限等重要消息（`display.notify`）。
- 进出池音效（`display.sounds`），BossBar 可选分开显示或合并为一条（`display.bossbar.mode`），BossBar 标题显示下次发放倒计时。

### 新的配置格式

- ponds.yml 按功能分层：`region`、`rewards.exp/money/points/items/commands`、`messages`；数量写 `5-20` 或 `10`，时长写 `30s`、`2m`、`1h30m`，坐标写 `"100, 64, 200"`。
- 没写的奖励不发放；插件保存时只写需要的项，并保留服主手写的注释。
- config.yml 重新分组（general / presence / daily-reset / display / security / storage），每项都有中文说明；删除了不生效的配置项。
- 新版本增加的配置项会自动补进现有文件（`general.auto-complete`）。
- 配错的值会在控制台指出具体位置（如 `ponds.vip.rewards.exp.every`）和回退到的默认值。

### 文字与界面

- 所有提示文字（包括全部管理命令输出）移入 messages.yml。
- 统一消息前缀和配色变量（`palette`），成功、提醒、错误一眼可分；改一处配色全局生效。
- 默认文案改为简洁风格；统一使用"挂机池"称呼。
- 帮助按分组显示、顺序固定，点击即可填入命令；`/yafk list`、`/yafk info` 改为可点击的信息面板。
- 选区工具改用隐藏标记识别，物品说明不再显示内部标识；旧版工具仍可使用。

### 新增命令

- `/yafk me`：玩家查看自己所在的池、下次奖励倒计时、今日收益和累计数据。
- `/yafk wand`：领取选区工具。
- `/yafk show [池ID]`：用粒子显示池的边界。
- `/yafk set` 新增 `region selection`（用新选区替换区域）、`teleport-entry here`、`commands.add/remove/clear`、`message.<名称>` 等设置项；1.0.x 的旧设置项名称仍可使用。
- `/yafk remove` 需要点击确认；`/yafk player` 支持离线玩家。

### 开发者

- API 保持兼容；新增 `YiyunAFKpondAPI#getSecondsUntilNextReward`。
- PlaceholderAPI 新增 `%yap_next_reward%`、`%yap_next_exp%`、`%yap_next_money%`、`%yap_next_point%`、`%yap_afk_players%`。
- 新增 55 个单元测试与集成测试（MockBukkit），覆盖配置迁移、统计日、进出池、坐椅子、发奖和数据保存。

## [1.0.8] - 2026-10-01

### 传送拦截重构（解决"不能直接传送到挂机池区域"的反馈）

- `security.teleport-intercept.enabled` 升级为 `mode: all / restricted / redirect / off`，默认 `restricted`：只拦截没有该池进入权限的传送，有权限的玩家传送落地后正常开始挂机（无权限传送由进入权限检查取消并提示）。旧配置 `enabled: true/false` 自动映射为 `all/off`。
- 新增 `ignored-causes` 放行列表，默认放行末影珍珠、紫颂果、旁观切换、下床等物理型传送。
- 新增 `redirect` 模式：不取消传送，改落到该池的 `teleport-entry-point` 入口点（ponds.yml 按池配置，也可用 `/yafk set <池ID> tpEntryPoint <x> <y> <z>` 设置）；未配置入口点的池回退为取消传送。
- 修复 `/yafk tp` 与自身传送拦截的冲突：插件内部传送现在登记白名单，持 `yiyunafkpond.pond.<池ID>` 权限的玩家可正常使用，不再被自己取消。
- 拦截提示由两条重复消息合并为一条，并加入"请步行进入挂机池"引导；新增 `player.teleport-redirect` 消息键，拦截消息统一从 messages.yml 读取。

### 修复

- 修复 `%yap_pond_<池ID>_<属性>%` 占位符无法匹配包含下划线的池 ID 的问题：现在按最后一个下划线拆分池 ID 与属性名。
- 统一新建池与加载池的默认值：`moneyMaxDaily` 默认 0（无上限；此前游戏内新建默认 6666 而手写配置缺省为 0）；`pointInterval` 默认 60 秒（此前新建默认 0，启用点券后任务会被跳过并告警）。
- 物品奖励每日计数写库改为同一事务内先删后插，避免中途失败丢失当日数据。
- 玩家退出时不再重复保存两次数据，也不再为从未加载数据的玩家创建空数据文件。
- 保存 ponds.yml 改为先写临时文件再原子替换，避免写入途中崩溃损坏配置。

### 新增

- 池 ID 创建时统一校验：只允许小写字母、数字、下划线和连字符（1-64 字符），命令与 API 路径一致生效。
- 配置热重载扩展到 ponds.yml 与 messages.yml：外部修改自动生效；插件自身的保存通过与内存快照比对自动忽略，不会触发无谓重载。

### 优化

- 挂机池在线人数统计（ActionBar 占位符、PAPI 变量与 API）直接读取追踪集合，不再逐个解析 Player 对象。
- 选区数据容器改为并发 Map，消除 Folia 多区域线程并发访问选区集合的竞态。
- 移除无调用者且会顺带修改追踪集合的 `PondManager#getPlayerCountInPond`，新增只读的 `getTrackedPlayerCount`。
- 精简 messages.yml：只保留实际生效的键，并在文件头说明按池消息的配置位置。

## [1.0.7] - 2026-08-24

### 新增

- 新增挂机池物品奖励，可与经验、Vault 金币、PlayerPoints 点券和控制台命令奖励独立启停、独立调度。
- 支持按相对权重随机抽取奖励条目，并可配置每周期抽取次数、单次触发概率和随机发放数量。
- 支持每名玩家、每个挂机池的每日成功抽取次数上限；`0` 表示不限制。
- 支持 `minecraft` 原版物品配置，以及通过 `/yafk item add` 捕获玩家主手完整物品。捕获模式会保留名称、Lore、附魔、CustomModelData、PDC 等 Bukkit 可序列化元数据。
- 新增背包溢出策略：`skip` 在空间不足时取消发放，`drop` 将无法放入的物品掉落在玩家脚下。
- 新增物品奖励管理命令：
  - `/yafk item add <池ID> <奖励ID> <权重> [最小数量] [最大数量]`
  - `/yafk item remove <池ID> <奖励ID>`
  - `/yafk item list <池ID>`
  - `/yafk item test <池ID> [玩家]`
- 新增 `/yafk set` 属性：`itemEnabled`、`itemInterval`、`itemRolls`、`itemChance`、`itemMaxDaily`、`itemOverflow`。
- 新增权限 `yiyunafkpond.admin.item` 与 `yiyunafkpond.reward.item`，并补齐命令 Tab 补全。
- 新增物品奖励获得、每日上限和背包空间不足消息。

### 数据与兼容性

- 物品奖励每日次数支持 YAML、SQLite 和 MySQL 持久化，并随每日重置、管理员重置和过期数据清理同步处理。
- 物品发放通过玩家实体调度器执行，兼容 Paper 与 Folia 的线程模型。
- 无效物品材质、损坏条目和非法数值会被安全跳过并记录日志，避免单条错误配置阻止整个挂机池加载。
- 单次抽取数量限制为最多 2304 个物品，避免误配置造成大量物品栈或掉落实体。

### 优化

- 数据库驱动改为按存储类型首次运行时自动下载并缓存到 `plugins/YiyunAFKpond/libs/`，插件 JAR 不再内置 MySQL、SQLite 和 HikariCP。
- 自动下载支持阿里云、华为云和 Maven Central 顺序回退，并对下载文件执行 SHA-256 校验。
- HikariCP 下载失败时，MySQL 自动回退为 JDBC 直连；核心数据库驱动不可用时才回退为 YAML。

### 验证

- Java 21 完整构建通过。
