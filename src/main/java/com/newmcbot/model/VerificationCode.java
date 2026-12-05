package com.newmcbot.model;

public final class VerificationCode {

    private final String code;
    private final String playerName;
    private final String playerUuid;
    private final String address;
    private final long createdAt;
    private final long expiresAt;

    public VerificationCode(String code, String playerName, String playerUuid, String address,
                            long createdAt, long expiresAt) {
        this.code = code;
        this.playerName = playerName;
        this.playerUuid = playerUuid;
        this.address = address;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public String code() {
        return code;
    }

    public String playerName() {
        return playerName;
    }

    public String playerUuid() {
        return playerUuid;
    }

    public String address() {
        return address;
    }

    public long createdAt() {
        return createdAt;
    }

    public long expiresAt() {
        return expiresAt;
    }

    public boolean isExpired() {
        return System.currentTimeMillis() >= expiresAt;
    }
}
