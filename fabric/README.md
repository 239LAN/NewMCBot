# NewBot（Fabric 移植版）

QQ 官方机器人绑定门禁的 Fabric 服务端模组，行为对齐原 Paper/Spigot 插件。

## 环境要求

- Minecraft 26.3
- Fabric Loader 0.20.1+
- Fabric API 0.169.0+26.3
- Java 25

## 安装

1. 把 `newbot-1.0.1.jar` 放进服务端 `mods/`。
2. 把 Fabric API 放进 `mods/`。
3. 首次启动生成 `config/NewBot/config.yml`，填入 `bot.app-id`、`bot.app-secret`、`group.openid`。
4. 重启服务器。

数据库默认在 `config/NewBot/bindings.db`（SQLite）；也支持 MySQL 多机共享与租约。

## 与 Paper 版的差异

- 登录拦截改为 Mixin 注入 `ServerLoginPacketListenerImpl#verifyLoginAndFinishConnectionSetup`，在认证完成、进入世界前判断。
- 没有 Bukkit 权限系统，`gate.bypass-permission` 改为 `gate.bypass-players` 玩家名列表；OP 仍由 `exempt-ops` 控制。
- 命令由 Brigadier 注册：`/newbot about|version|help|status|reload|list|bind|unbind|code|group`。
- 其他配置项、验证码、绑定上限、尝试锁定、频率限制、租约、退群解绑逻辑保持不变。

## 构建

```bash
JAVA_HOME=/path/to/jdk-25 ./gradlew build
```

产物：`build/libs/newbot-1.0.1.jar`。
