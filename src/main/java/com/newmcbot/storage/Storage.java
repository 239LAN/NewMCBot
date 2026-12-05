package com.newmcbot.storage;

import com.newmcbot.model.Binding;

import java.util.List;

public interface Storage extends AutoCloseable {

    void init() throws Exception;

    List<Binding> loadAll();

    Binding findByPlayer(String playerNameLower);

    boolean insert(Binding binding);

    boolean deleteByPlayer(String playerNameLower);

    int deleteByOpenid(String memberOpenid);

    void updateUuid(String playerNameLower, String uuid);

    void log(String action, String memberOpenid, String playerName, String operator, String detail);

    int countBindings();

    boolean acquireLease(String appId, String serverId, String instanceId, long ttlMillis);

    boolean renewLease(String appId, String instanceId, long ttlMillis);

    void releaseLease(String appId, String instanceId);

    String leaseStatus(String appId);

    @Override
    void close();
}
