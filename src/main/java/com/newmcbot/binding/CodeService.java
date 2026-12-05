package com.newmcbot.binding;

import com.newmcbot.config.PluginConfig;
import com.newmcbot.model.VerificationCode;
import com.newmcbot.util.Text;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存验证码：登录被拒时生成，群内绑定后作废。
 * 重启丢失可接受——玩家重新连接会拿到新码。
 */
public final class CodeService {

    /** 去掉 0O1IL，避免玩家抄错 */
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private final SecureRandom random = new SecureRandom();
    private final int length;
    private final long ttlMillis;
    private final Map<String, VerificationCode> byCode = new ConcurrentHashMap<>();
    private final Map<String, String> byPlayer = new ConcurrentHashMap<>();

    public CodeService(PluginConfig config) {
        this.length = config.codeLength();
        this.ttlMillis = config.codeTtlSeconds() * 1000L;
    }

    public synchronized VerificationCode getOrCreate(String playerName, UUID uuid, String address) {
        String playerKey = Text.lower(playerName);
        String existingCode = byPlayer.get(playerKey);
        if (existingCode != null) {
            VerificationCode existing = byCode.get(existingCode);
            if (existing != null && !existing.isExpired()) {
                return existing;
            }
            byCode.remove(existingCode);
            byPlayer.remove(playerKey);
        }

        String code = generateUnique();
        long now = System.currentTimeMillis();
        VerificationCode verification = new VerificationCode(
                code,
                playerName,
                uuid == null ? null : uuid.toString(),
                address,
                now,
                now + ttlMillis
        );
        byCode.put(code, verification);
        byPlayer.put(playerKey, code);
        return verification;
    }

    public VerificationCode find(String code) {
        if (code == null || code.isEmpty()) {
            return null;
        }
        VerificationCode verification = byCode.get(code.toUpperCase(Locale.ROOT));
        if (verification == null) {
            return null;
        }
        if (verification.isExpired()) {
            invalidate(verification);
            return null;
        }
        return verification;
    }

    public VerificationCode findByPlayer(String playerName) {
        String code = byPlayer.get(Text.lower(playerName));
        return code == null ? null : find(code);
    }

    public synchronized void invalidate(VerificationCode verification) {
        if (verification == null) {
            return;
        }
        byCode.remove(verification.code());
        byPlayer.remove(Text.lower(verification.playerName()), verification.code());
    }

    public synchronized void cleanup() {
        byCode.entrySet().removeIf(entry -> entry.getValue().isExpired());
        byPlayer.entrySet().removeIf(entry -> !byCode.containsKey(entry.getValue()));
    }

    private String generateUnique() {
        for (int attempt = 0; attempt < 32; attempt++) {
            StringBuilder builder = new StringBuilder(length);
            for (int i = 0; i < length; i++) {
                builder.append(ALPHABET[random.nextInt(ALPHABET.length)]);
            }
            String code = builder.toString();
            if (!byCode.containsKey(code)) {
                return code;
            }
        }
        throw new IllegalStateException("验证码空间耗尽");
    }
}
