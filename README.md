# NewBot

作者：**239LAN_**　许可：**AGPL-3.0**　仓库：https://github.com/239LAN/NewMCBot

Minecraft 服务器的 QQ 官方机器人绑定门禁插件。未完成 QQ 绑定的玩家无法进入服务器，绑定操作须在指定群内完成。

- 未绑定玩家登录时被拒绝并断开，断开界面显示群号、机器人名称与验证码
- 玩家在群内发送 `@机器人 绑定 验证码`，将 QQ（`member_openid`）与游戏名关联
- 单个 QQ 默认最多绑定 2 个游戏名；单个服务器仅接受一个指定群；单个机器人仅服务一个服务器
- 玩家退群时自动解绑，亦可通过 `解绑 游戏名` 主动解绑
- 采用 WSS 长连接，支持心跳、断线重连与会话恢复
- 默认使用 SQLite，可选 MySQL；提供审计日志与机器人租约机制，避免同一 AppID 多实例同时在线

完整部署流程见 [部署与配置教程](./docs/setup.md)，涵盖开发者账号注册、机器人创建、事件订阅、插件配置与功能验收。

Fabric 移植版源码位于 [`fabric/`](./fabric)，构建与安装说明见 [fabric/README.md](./fabric/README.md)。

---

## 1. 环境要求

| 项目 | 要求 |
| --- | --- |
| 服务端 | Paper / Spigot 1.21.1、1.21.11、26.1.2、26.2、26.3；Folia 仅 26.3 |
| Java | 1.21.x 需 Java 21；26.x 需 Java 25（插件以 Java 21 编译，可在更高版本运行） |
| QQ 机器人 | 已在 [QQ 开放平台](https://q.qq.com/) 创建，并取得 AppID 与 AppSecret |
| 机器人能力 | 已开通群聊能力，且已被邀请进入目标群 |
| 群成员事件 | 建议授予机器人群管理员权限，并确认 `GROUP_MEMBER_EVENT (1<<24)` 具备订阅权限 |

> 关于 `1<<24`：新版开放平台后台可能仅以开关形式提供该项权限。若订阅未获授权，网关将返回关闭码 `4014`，插件会自动降级为仅订阅群消息：退群解绑不可用，其余功能正常，并在控制台输出告警。缺少该权限不会导致服务器登录流程阻塞。

---

## 2. 安装

1. 将 `NewBot-1.0.1-bukkit.jar` 放入 `plugins/` 目录。
2. 启动一次服务器，生成 `plugins/NewBot/config.yml`。
3. 按第 3 节完成配置。
4. 重启服务器（`/reload` 无法保证第三方插件状态完整重建，建议重启）。

### 构建

```bash
chmod +x build.sh
./build.sh
# 产物：target/NewBot-1.0.1.jar（已 shade okhttp / gson / sqlite / mysql 驱动）
```

`build.sh` 会将版本号、构建时间与 git commit 写入 `build.properties`，`/newbot version` 读取该文件。亦可直接执行 `mvn package`，此时构建信息显示为 `dev / unknown`。

---

## 3. 配置步骤

### 3.1 填写机器人信息

```yaml
bot:
  app-id: "<AppID>"
  app-secret: "<AppSecret>"   # 或 ${NEWBOT_SECRET} 从环境变量读取
  sandbox: false
```

### 3.2 获取群的 group_openid

官方接口使用 `group_openid` 而非群号，可通过以下两种方式获取。

**方式 A（推荐）**：将机器人邀请进入目标群，控制台将输出：

```
[QQ] 机器人被加入群 group_openid=XXXXXXXXXXXXXXXX（如为目标群，请填入 config.yml 的 group.openid）
```

**方式 B**：在群内发送任意一条 @ 机器人消息，控制台将输出 `发现群 group_openid=...`；亦可执行 `/newbot group` 查看最近活跃的群。

将该值填入配置：

```yaml
group:
  openid: "XXXXXXXXXXXXXXXX"
  number: "123456789"   # 玩家看到的群号，仅用于踢出提示文案
```

### 3.3 预留管理员访问方式

默认配置 `gate.fail-mode: closed`：机器人未就绪时，未绑定玩家一律拒绝登录。首次配置时须确保满足以下任一条件：

- 以 OP 身份进入（`gate.exempt-ops: true`），或
- 拥有 `newbot.bypass` 权限，或
- 事先通过控制台执行 `/newbot bind <游戏名> <openid>` 完成手动绑定

配置完成后重启，控制台应输出：

```
[QQ] 已就绪，机器人: xxx
[NewBot] 已启用 | 群=... | 存储=sqlite | fail-mode=CLOSED
```

---

## 4. 玩家操作流程

1. 玩家连接服务器。
2. 未完成绑定时，连接被拒绝，断开界面显示：

   ```
   你还未绑定QQ
   请加入QQ群123456789
   发送@机器人 绑定 ABCD2345
   ```

3. 玩家加入指定群，发送 `@机器人 绑定 ABCD2345`。
4. 机器人回复「绑定成功：Steve（1/2），请重新进入服务器」。
5. 玩家重新连接，正常进入服务器。
6. 玩家退出群聊后，该 QQ 的全部绑定自动解除。
7. 玩家亦可发送 `@机器人 解绑 Steve` 主动解绑。

群内指令：

| 指令 | 说明 |
| --- | --- |
| `@机器人 绑定 验证码` | 将当前 QQ 与此前登录的游戏名绑定 |
| `@机器人 解绑 游戏名` | 解绑本人名下的指定游戏名 |
| `@机器人 我的绑定` | 查看已绑定的游戏名与剩余名额 |
| `@机器人 帮助` | 显示指令说明 |

> 插件仅处理指定群的 @ 消息，其他群消息与私聊消息一律忽略。

---

## 5. 管理命令

命令为 `/newbot`，管理权限 `newbot.admin`（默认授予 OP）。`about`、`version`、`help` 对所有玩家开放，其余子命令需要该权限。

| 命令 | 说明 |
| --- | --- |
| `/newbot about` | 插件简介、作者 `239LAN_`、仓库地址、许可 |
| `/newbot version` | 版本号、构建时间、git commit、适配版本 |
| `/newbot status` | 机器人状态、群配置、绑定数量、存储、租约、intents |
| `/newbot reload` | 重载配置并重建连接（存储类型变更须重启） |
| `/newbot list [页]` | 绑定列表，每页 10 条 |
| `/newbot bind <游戏名> <openid>` | 应急手动绑定 |
| `/newbot unbind <游戏名>` | 强制解绑 |
| `/newbot code <游戏名>` | 查看该玩家当前验证码与剩余有效期 |
| `/newbot group` | 指定群配置与最近活跃的群 |

---

## 6. 配置说明

```yaml
server-id: "mc-1"        # 本服务器唯一标识，写入租约；一个机器人仅服务一个服务器

bot:
  app-id: ""
  app-secret: ""          # 支持 ${ENV_NAME}
  sandbox: false
  name: ""                # 留空则自动从 /users/@me 获取
  intents: 50331648       # 1<<25 | 1<<24

group:
  openid: ""              # 唯一生效群
  number: ""              # 展示用群号

binding:
  max-accounts: 2         # 单个 QQ 最多绑定的游戏名数量
  code-length: 8          # 验证码长度（字符集已排除 0O1IL）
  code-ttl-seconds: 600   # 有效期 10 分钟
  code-max-attempts: 5    # 连续输错达到该次数后锁定 10 分钟
  rate-limit-per-minute: 5

gate:
  bypass-permission: "newbot.bypass"
  exempt-ops: true
  fail-mode: closed       # closed=机器人未就绪时拒绝登录；open=放行并记录审计
  kick-on-unbind: false   # 退群解绑后是否将在线玩家踢出
  kick-message: |
    你还未绑定QQ
    请加入QQ群{group}
    发送@{bot} 绑定 {code}

storage:
  type: sqlite            # sqlite | mysql
  mysql:
    host: 127.0.0.1
    port: 3306
    database: newbot
    username: root
    password: ""
    table-prefix: "newbot_"

lease:
  enabled: true
  ttl-seconds: 90
  renew-seconds: 30
```

**验证码规则**：长度 8 位，字符集为 `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`（已排除易混字符）；一次性使用，默认有效期 10 分钟；同一玩家重复登录时复用尚未过期的验证码。

**绑定规则**：

- 单个 `member_openid` 最多绑定 `max-accounts` 个游戏名
- 单个游戏名仅可被一个 openid 占用（由数据库唯一索引保证并发一致性）
- 解绑须由同一 openid 发起；管理员可强制解绑

---

## 7. 数据与存储

SQLite 数据库默认位于 `plugins/NewBot/bindings.db`，包含三张表：

- `binding`：`member_openid`、`player_name`、`player_name_lower`（唯一索引）、`player_uuid`、`bound_at`、`bound_group`
- `binding_log`：`BIND` / `UNBIND` / `GROUP_LEAVE_UNBIND` / `ADMIN_BIND` / `ADMIN_UNBIND` / `FAIL_OPEN`
- `bot_lease`：`app_id`（主键）、`server_id`、`instance_id`、`expires_at`

MySQL 用于多机共享租约。**租约机制依赖共享存储**：跨机器或多实例部署时，各服务器须连接同一 MySQL 数据库；SQLite 仅适用于单实例部署。

---

## 8. 常见问题

**Q：控制台报告关闭码 4014**

表示未获得 `1<<24` 订阅权限。插件会自动降级为仅订阅群消息并重连，退群解绑不可用；`/newbot status` 将显示「退群解绑: 不可用」。请在开放平台开通群成员事件，或将 `bot.intents` 调整为 `33554432`。

**Q：控制台报告关闭码 4004**

表示 AppSecret 错误或 access_token 失效。插件会先刷新 token 并重试一次；若仍失败，请检查 `app-id` 与 `app-secret`。

**Q：第二个服务器连接同一机器人时提示租约被占用**

该行为符合设计预期。同一 AppID 仅允许一个实例连接 WSS，以避免重复回复与顶号。请为第二个服务器配置独立的 AppID，或使第一个服务器下线。

**Q：机器人未配置时全服无法登录**

此为 `fail-mode: closed` 的预期行为。请先以 OP 身份进入或完成手动绑定，也可临时将 `fail-mode` 调整为 `open`。

**Q：玩家改名后绑定失效**

绑定以游戏名为准。首次成功登录会记录 UUID，但改名后仍需管理员执行 `/newbot unbind 旧名` 并重新绑定。

**Q：离线模式服务器是否安全**

不具备安全性。离线模式下任意用户均可冒用他人游戏名进入，绑定机制形同虚设。须开启正版验证，或配合 AuthMe 等登录插件使用。该限制源于 Minecraft 协议本身，插件无法弥补。

**Q：基岩版 / Geyser 玩家**

Floodgate 会为游戏名添加 `.` 或 `*` 前缀，当前版本未作剥离处理，可能导致绑定失败。如需支持，可在 `Text#isValidPlayerName` 调用前增加前缀处理。

**Q：执行 `/newbot reload` 后机器人未重连**

reload 会重建连接与租约；若修改了 `storage` 类型，须重启服务器。可通过控制台 `[QQ] 状态:` 日志确认。

---

## 9. 安全建议

- `app-secret` 建议通过 `${ENV_NAME}` 从环境变量注入，不应提交至 Git 仓库
- 定期备份 `bindings.db`
- 建议授予机器人群管理员权限，否则可能无法接收群成员事件
- 退群解绑依赖事件推送；机器人离线期间发生的退群操作会遗留脏数据，建议定期通过 `/newbot list` 抽查，或后续增加群成员列表对账机制
- 验证码属于「持有即可用」的凭据：有效期 10 分钟且一次性使用，请勿截图或发布至公开频道

---

## 10. 已验证 / 未验证

已验证：

- Spigot 1.21.1、五个 Paper 版本（1.21.1、1.21.11、26.1.2、26.2、26.3）与 Folia 26.3 加载、启用、SQLite 建表、命令输出
- 协议级模拟登录：未绑定被拒绝、提示文案含群号与验证码、重复登录复用同一验证码
- 管理员手动绑定后同一玩家可正常进入；解绑后再次被拒绝
- 单个 openid 第 3 个账号被上限拦截；同一游戏名被其他 openid 绑定时被拒
- 控制台命令与状态输出
- `/newbot about`、`/newbot version` 输出（含作者 239LAN_ 与仓库地址）
- 编译打包（Java 21）

需在真实机器人环境验证：

- `1<<24` 权限与 `GROUP_MEMBER_REMOVE` 事件的实际推送
- 群 @ 消息 content 的实际形态（官方文档称已移除 @ 前缀）
- 被动回复的频控与 msg_seq 行为
- 两个实例的租约抢占

---

## 11. 目录结构

```
NewBot/
├── pom.xml
├── build.sh              # 写入构建信息后打包
├── LICENSE               # AGPL-3.0
├── README.md
├── docs/
│   └── setup.md          # 部署与配置教程
└── src/main/
    ├── java/com/newbot/
    │   ├── NewBotPlugin.java
    │   ├── binding/      绑定、验证码、限流
    │   ├── command/      /newbot（about、version、管理）
    │   ├── config/       配置快照
    │   ├── gate/         登录门禁
    │   ├── model/        Binding / VerificationCode
    │   ├── qq/           token、OpenAPI、WSS 网关、事件
    │   ├── storage/      SQLite / MySQL
    │   └── util/         Text / BuildInfo
    └── resources/
        ├── config.yml
        └── plugin.yml
```

---

## 12. 许可

本项目以 **GNU Affero General Public License v3.0** 发布，全文见 [LICENSE](./LICENSE)。

```
NewBot - QQ bot binding gate for Minecraft servers
Copyright (C) 2026 239LAN_

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as published
by the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
```

概括而言：允许自行使用、修改与分发；分发修改版本时须同样以 AGPL 授权并提供完整源码；通过网络提供服务时，须向使用者提供源码。本软件按「现状」提供，不附带任何明示或暗示的担保。
