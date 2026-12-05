# NewMCBot

作者 **239LAN_** · 许可 **AGPL-3.0** · https://github.com/239LAN/NewMCBot

Minecraft 服务器的 QQ 官方机器人绑定门禁：**没绑定 QQ 的玩家进不来，绑定必须在指定群里完成。**

- 未绑定玩家登录时被踢出，断线界面直接给出群号、机器人和验证码
- 玩家在群里 `@机器人 绑定 验证码`，把 QQ（`member_openid`）和游戏名绑定
- 一个 QQ 默认最多绑 2 个游戏名；一个服只认一个群；一个机器人只服务一个服
- 退群自动解绑；也可以 `解绑 游戏名` 主动解绑
- WSS 长连接、心跳、断线重连、会话恢复
- SQLite 默认，可选 MySQL；带审计日志和机器人租约（防顶号）

---

## 1. 环境要求

| 项目 | 要求 |
| --- | --- |
| 服务端 | Paper / Spigot 1.20.1+，Java 17+（已在 Paper 1.20.1 验证加载） |
| QQ 机器人 | 已在 [QQ 开放平台](https://q.qq.com/) 创建，拿到 AppID / AppSecret |
| 机器人能力 | 已开通群聊能力，且已被拉进目标群 |
| 群成员事件 | 建议给机器人**群管理员**，并确认 `GROUP_MEMBER_EVENT (1<<24)` 有权限 |

> 关于 `1<<24`：新版后台可能只是一个开关。插件连不上时会返回 close code `4014`，此时会自动降级为「只订阅群消息」，退群解绑不可用，其余功能正常，并在控制台红字提示。拿不到权限不会导致全服登录被卡死。

---

## 2. 安装

1. 把 `NewMCBot-1.0.0.jar` 放进 `plugins/`。
2. 启动一次服务器，生成 `plugins/NewMCBot/config.yml`。
3. 按下一节填配置。
4. 重启服务器（`/reload` 不保证第三方插件状态，建议重启）。

### 构建

```bash
chmod +x build.sh
./build.sh
# 产物：target/NewMCBot-1.0.0.jar（已 shade okhttp / gson / sqlite / mysql 驱动）
```

`build.sh` 会把版本号、构建时间、git commit 写进 `build.properties`，`/newmcbot version` 读的就是它。直接用 `mvn package` 也能构建，只是构建信息显示为 `dev / unknown`。

---

## 3. 配置步骤

### 3.1 填机器人信息

```yaml
bot:
  app-id: "你的AppID"
  app-secret: "你的AppSecret"   # 或 ${NEWMCBOT_SECRET} 从环境变量读
  sandbox: false
```

### 3.2 拿到群的 group_openid

官方接口用的是 `group_openid`，不是群号。两种方式：

**方式 A（推荐）**：把机器人拉进目标群，控制台会打印：

```
[QQ] 机器人被加入群 group_openid=XXXXXXXXXXXXXXXX（如为目标群，请填入 config.yml 的 group.openid）
```

**方式 B**：在群里 @ 机器人随便发一句话，控制台同样会打印 `发现群 group_openid=...`；也可以执行 `/newmcbot group` 查看最近活跃的群。

把这个值填进：

```yaml
group:
  openid: "XXXXXXXXXXXXXXXX"
  number: "123456789"   # 玩家看到的群号，只用于踢人文案
```

### 3.3 先给自己留后路

默认 `gate.fail-mode: closed`：机器人没就绪时，未绑定玩家一律拒绝登录。第一次配置时请确保：

- 你是 OP（`gate.exempt-ops: true`），或
- 你有 `newmcbot.bypass` 权限，或
- 先用控制台 `/newmcbot bind <你的游戏名> <你的openid>` 手动绑定

配置完成后重启，控制台应出现：

```
[QQ] 已就绪，机器人: xxx
[NewMCBot] 已启用 | 群=... | 存储=sqlite | fail-mode=CLOSED
```

---

## 4. 玩家侧流程

1. 玩家连接服务器。
2. 未绑定 → 被踢，断线界面显示：

   ```
   你还未绑定QQ
   请加入QQ群123456789
   发送@机器人 绑定 ABCD2345
   ```

3. 玩家进群，发送 `@机器人 绑定 ABCD2345`。
4. 机器人回复「绑定成功：Steve（1/2），请重新进入服务器」。
5. 玩家重新连接，正常进入。
6. 玩家退群 → 该 QQ 的所有绑定自动解除。
7. 玩家也可以发送 `@机器人 解绑 Steve` 主动解绑。

群内指令：

| 指令 | 说明 |
| --- | --- |
| `@机器人 绑定 验证码` | 绑定当前 QQ 与此前登录的游戏名 |
| `@机器人 解绑 游戏名` | 解绑自己的某个游戏名 |
| `@机器人 我的绑定` | 查看已绑定的游戏名和名额 |
| `@机器人 帮助` | 指令提示 |

> 只处理指定群的 @ 消息；其他群、私聊消息一律忽略。

---

## 5. 管理命令

`/newmcbot`，权限 `newmcbot.admin`（默认 OP）。`about` / `version` / `help` 所有玩家可用，其余子命令需要该权限。

| 命令 | 说明 |
| --- | --- |
| `/newmcbot about` | 插件简介、作者 `239LAN_`、仓库地址、许可 |
| `/newmcbot version` | 版本号、构建时间、git commit、适配版本 |
| `/newmcbot status` | 机器人状态、群、绑定数、存储、租约、intents |
| `/newmcbot reload` | 重载配置并重连（storage 变更需重启） |
| `/newmcbot list [页]` | 绑定列表，每页 10 条 |
| `/newmcbot bind <游戏名> <openid>` | 应急手动绑定 |
| `/newmcbot unbind <游戏名>` | 强制解绑 |
| `/newmcbot code <游戏名>` | 查看该玩家当前验证码和剩余时间 |
| `/newmcbot group` | 指定群配置 + 最近活跃的群 |

---

## 6. 配置说明

```yaml
server-id: "mc-1"        # 本服唯一标识，写进租约；一 bot 只服务一个服

bot:
  app-id: ""
  app-secret: ""          # 支持 ${ENV_NAME}
  sandbox: false
  name: ""                # 留空自动从 /users/@me 取
  intents: 50331648       # 1<<25 | 1<<24

group:
  openid: ""              # 唯一生效群
  number: ""              # 展示用群号

binding:
  max-accounts: 2         # 一个 QQ 最多绑几个游戏名
  code-length: 8          # 验证码长度（去掉了 0O1IL）
  code-ttl-seconds: 600   # 10 分钟有效
  code-max-attempts: 5    # 连续输错几次锁定 10 分钟
  rate-limit-per-minute: 5

gate:
  bypass-permission: "newmcbot.bypass"
  exempt-ops: true
  fail-mode: closed       # closed=机器人离线拒绝登录；open=放行并记录
  kick-on-unbind: false   # 退群解绑后是否踢掉在线玩家
  kick-message: |
    你还未绑定QQ
    请加入QQ群{group}
    发送@{bot} 绑定 {code}

storage:
  type: sqlite            # sqlite | mysql
  mysql:
    host: 127.0.0.1
    port: 3306
    database: newmcbot
    username: root
    password: ""
    table-prefix: "newmcbot_"

lease:
  enabled: true
  ttl-seconds: 90
  renew-seconds: 30
```

**验证码规则**：8 位，字母表为 `ABCDEFGHJKLMNPQRSTUVWXYZ23456789`（去掉易混字符）；一次性、默认 10 分钟；同一玩家重复登录复用未过期的码。

**绑定规则**：
- 一个 `member_openid` ≤ `max-accounts` 个游戏名
- 一个游戏名只能被一个 openid 占用（数据库唯一索引兜底并发）
- 解绑必须同 openid；管理员可强制解绑

---

## 7. 数据与存储

SQLite 默认在 `plugins/NewMCBot/bindings.db`，三张表：

- `binding`：`member_openid`、`player_name`、`player_name_lower`（唯一）、`player_uuid`、`bound_at`、`bound_group`
- `binding_log`：`BIND` / `UNBIND` / `GROUP_LEAVE_UNBIND` / `ADMIN_BIND` / `ADMIN_UNBIND` / `FAIL_OPEN`
- `bot_lease`：`app_id`（主键）、`server_id`、`instance_id`、`expires_at`

MySQL 用于多机共享租约；**租约依赖共享存储**——跨机器/多实例必须让两个服连同一个 MySQL 库，SQLite 只适合单实例。

---

## 8. 常见问题

**Q：控制台报 close code 4014**
没有 `1<<24` 权限。插件会自动降级为只收群消息并重连，退群解绑不可用；`/newmcbot status` 会显示「退群解绑: 不可用」。去开放平台开通群成员事件，或把 `bot.intents` 改成 `33554432`。

**Q：控制台报 close code 4004**
AppSecret 错误或 access_token 失效。插件会先刷新 token 重试一次，仍失败则检查 `app-id` / `app-secret`。

**Q：第二个服连同一个机器人，提示租约被占用**
这是设计行为。同一个 AppID 只能有一个实例连 WS，避免双份回复/顶号。把第二个服的 `bot.app-id` 换掉，或让第一个服下线。

**Q：机器人没配置时全服进不去**
`fail-mode: closed` 的正常表现。先 OP 进入或手动绑定，或者临时改 `fail-mode: open`。

**Q：玩家改名后绑定失效**
绑定按游戏名。首次成功登录会记录 UUID，但改名仍需要管理员 `/newmcbot unbind 旧名` 后重新绑定。

**Q：离线模式服务器安全吗**
不安全。离线模式任何人都能用别人的名字进服，绑定等于失效。必须开正版验证，或配合 AuthMe 一类登录插件。这是协议层限制，不是插件能补的。

**Q：基岩版 / Geyser 玩家**
Floodgate 会给名字加 `.` 或 `*` 前缀，当前版本未做剥离，可能绑定失败。需要的话在 `Text#isValidPlayerName` 前做前缀处理。

**Q：`/newmcbot reload` 后机器人没重连**
reload 会重建连接和租约；如果 `storage` 改了类型，必须重启服务器。看控制台 `[QQ] 状态:`。

---

## 9. 安全建议

- `app-secret` 用 `${ENV_NAME}`，不要提交到 Git
- 定期备份 `bindings.db`
- 给机器人**群管理员**，否则可能收不到群成员事件
- 退群解绑依赖事件推送；如果机器人离线期间有人退群，会留下脏数据，建议定期用 `/newmcbot list` 抽查，或后续加群成员列表对账
- 验证码是「持有即可用」的凭据：10 分钟有效、一次性，别截图发到公开频道

---

## 10. 已验证 / 未验证

已验证：

- Paper 1.20.1 加载、启用、SQLite 建表、配置生成
- 协议级模拟登录：未绑定被踢、文案含群号与验证码、重复登录复用同一验证码
- 管理员手动绑定后同一玩家可正常进入；解绑后再次被踢
- 一个 openid 第 3 个账号被上限拦截；同一游戏名被其他 openid 绑定时被拒
- 控制台命令、状态输出
- `/newmcbot about`、`/newmcbot version` 输出（含作者 239LAN_ 与仓库地址）
- 编译打包（Java 17）

需要在真实机器人环境验证：

- `1<<24` 权限与 `GROUP_MEMBER_REMOVE` 实际推送
- 群 @ 消息 content 的真实形态（文档说已去 @ 前缀）
- 被动回复的频控与 msg_seq 行为
- 两个实例的租约抢占

---

## 11. 目录

```
NewMCBot/
├── pom.xml
├── build.sh              # 写入构建信息后打包
├── LICENSE               # AGPL-3.0
├── README.md
└── src/main/
    ├── java/com/newmcbot/
    │   ├── NewMCBotPlugin.java
    │   ├── binding/      绑定、验证码、限流
    │   ├── command/      /newmcbot（about、version、管理）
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
NewMCBot - QQ bot binding gate for Minecraft servers
Copyright (C) 2026 239LAN_

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as published
by the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.
```

简单说：可以自用、修改、分发；**分发修改版时必须同样以 AGPL 开源并提供源码**，通过网络提供服务时也要向使用者提供源码。软件按「现状」提供，不附带任何担保。

