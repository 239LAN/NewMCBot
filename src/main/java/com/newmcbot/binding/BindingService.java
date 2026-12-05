package com.newmcbot.binding;

import com.newmcbot.NewMCBotPlugin;
import com.newmcbot.model.Binding;
import com.newmcbot.storage.Storage;
import com.newmcbot.util.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 绑定关系：内存缓存 + 数据库。
 * 登录热路径只读缓存；写操作集中在 QQ 线程 / 管理命令，方法级同步。
 */
public final class BindingService {

    private final NewMCBotPlugin plugin;
    private final Storage storage;

    private final Map<String, Binding> byPlayer = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> byOpenid = new ConcurrentHashMap<>();

    public BindingService(NewMCBotPlugin plugin, Storage storage) {
        this.plugin = plugin;
        this.storage = storage;
    }

    public synchronized void load() {
        byPlayer.clear();
        byOpenid.clear();
        for (Binding binding : storage.loadAll()) {
            byPlayer.put(binding.playerNameLower(), binding);
            byOpenid.computeIfAbsent(binding.memberOpenid(), k -> ConcurrentHashMap.newKeySet())
                    .add(binding.playerNameLower());
        }
        plugin.getLogger().info("已加载 " + byPlayer.size() + " 条绑定");
    }

    public Binding findByPlayer(String playerName) {
        return byPlayer.get(Text.lower(playerName));
    }

    public List<Binding> findByOpenid(String memberOpenid) {
        Set<String> names = byOpenid.get(memberOpenid);
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        List<Binding> result = new ArrayList<>(names.size());
        for (String name : names) {
            Binding binding = byPlayer.get(name);
            if (binding != null) {
                result.add(binding);
            }
        }
        return result;
    }

    public int count() {
        return byPlayer.size();
    }

    public List<Binding> all() {
        List<Binding> list = new ArrayList<>(byPlayer.values());
        list.sort(Comparator.comparing(Binding::playerNameLower));
        return list;
    }

    public synchronized BindStatus bind(String memberOpenid, String playerName, String groupOpenid) {
        if (!Text.isValidPlayerName(playerName)) {
            return BindStatus.INVALID_NAME;
        }
        String lower = Text.lower(playerName);
        Binding existing = byPlayer.get(lower);
        if (existing != null) {
            return existing.memberOpenid().equals(memberOpenid) ? BindStatus.ALREADY : BindStatus.TAKEN;
        }

        Set<String> owned = byOpenid.getOrDefault(memberOpenid, Set.of());
        if (owned.size() >= plugin.config().maxAccounts()) {
            return BindStatus.LIMIT;
        }

        Binding binding = new Binding(0L, memberOpenid, playerName, lower, null,
                System.currentTimeMillis(), groupOpenid);
        if (!storage.insert(binding)) {
            Binding raced = storage.findByPlayer(lower);
            if (raced != null && raced.memberOpenid().equals(memberOpenid)) {
                return BindStatus.ALREADY;
            }
            return BindStatus.TAKEN;
        }

        byPlayer.put(lower, binding);
        byOpenid.computeIfAbsent(memberOpenid, k -> ConcurrentHashMap.newKeySet()).add(lower);
        storage.log("BIND", memberOpenid, playerName, "qq", "group=" + groupOpenid);
        plugin.getLogger().info("[绑定] " + Text.shortOpenid(memberOpenid) + " -> " + playerName);
        return BindStatus.OK;
    }

    public synchronized boolean unbind(String memberOpenid, String playerName) {
        String lower = Text.lower(playerName);
        Binding binding = byPlayer.get(lower);
        if (binding == null || !binding.memberOpenid().equals(memberOpenid)) {
            return false;
        }
        storage.deleteByPlayer(lower);
        removeCache(binding);
        storage.log("UNBIND", memberOpenid, binding.playerName(), "qq", "");
        plugin.getLogger().info("[绑定] 解绑 " + Text.shortOpenid(memberOpenid) + " -/-> " + binding.playerName());
        return true;
    }

    public synchronized int unbindAll(String memberOpenid) {
        Set<String> names = byOpenid.remove(memberOpenid);
        if (names == null || names.isEmpty()) {
            return 0;
        }
        int removed = 0;
        for (String name : new ArrayList<>(names)) {
            Binding binding = byPlayer.remove(name);
            if (binding != null) {
                storage.deleteByPlayer(name);
                removed++;
            }
        }
        storage.deleteByOpenid(memberOpenid);
        storage.log("GROUP_LEAVE_UNBIND", memberOpenid, "", "system", "count=" + removed);
        plugin.getLogger().info("[绑定] 退群自动解绑 " + Text.shortOpenid(memberOpenid)
                + "，共 " + removed + " 个游戏名");
        return removed;
    }

    public synchronized boolean adminUnbind(String playerName) {
        String lower = Text.lower(playerName);
        Binding binding = byPlayer.remove(lower);
        if (binding == null) {
            return false;
        }
        storage.deleteByPlayer(lower);
        Set<String> names = byOpenid.get(binding.memberOpenid());
        if (names != null) {
            names.remove(lower);
            if (names.isEmpty()) {
                byOpenid.remove(binding.memberOpenid());
            }
        }
        storage.log("ADMIN_UNBIND", binding.memberOpenid(), binding.playerName(), "console", "");
        plugin.getLogger().info("[绑定] 管理员解绑 " + binding.playerName());
        return true;
    }

    public synchronized BindStatus adminBind(String memberOpenid, String playerName) {
        BindStatus status = bind(memberOpenid, playerName, "");
        if (status == BindStatus.OK) {
            storage.log("ADMIN_BIND", memberOpenid, playerName, "console", "");
        }
        return status;
    }

    /**
     * 首次成功登录时回写 UUID，供后续改名排查使用。
     */
    public void touchUuid(Binding binding, UUID uuid) {
        if (uuid == null) {
            return;
        }
        String value = uuid.toString();
        if (value.equals(binding.playerUuid())) {
            return;
        }
        Binding updated = binding.withUuid(value);
        byPlayer.put(updated.playerNameLower(), updated);
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin,
                () -> storage.updateUuid(updated.playerNameLower(), value));
    }

    private void removeCache(Binding binding) {
        byPlayer.remove(binding.playerNameLower());
        Set<String> names = byOpenid.get(binding.memberOpenid());
        if (names != null) {
            names.remove(binding.playerNameLower());
            if (names.isEmpty()) {
                byOpenid.remove(binding.memberOpenid());
            }
        }
    }
}
