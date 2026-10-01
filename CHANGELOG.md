# 更新日志

本项目的重要更新均记录在此文件中。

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
