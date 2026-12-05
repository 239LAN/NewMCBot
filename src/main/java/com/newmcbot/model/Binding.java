package com.newmcbot.model;

public record Binding(
        long id,
        String memberOpenid,
        String playerName,
        String playerNameLower,
        String playerUuid,
        long boundAt,
        String boundGroup
) {

    public Binding withId(long newId) {
        return new Binding(newId, memberOpenid, playerName, playerNameLower, playerUuid, boundAt, boundGroup);
    }

    public Binding withUuid(String newUuid) {
        return new Binding(id, memberOpenid, playerName, playerNameLower, newUuid, boundAt, boundGroup);
    }
}
