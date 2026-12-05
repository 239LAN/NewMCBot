package com.newmcbot.qq;

public interface QqEventHandler {

    void onReady(String botName);

    void onGroupAtMessage(String groupOpenid, String memberOpenid, String content,
                          String messageId, String nickname);

    void onGroupMemberRemove(String groupOpenid, String memberOpenid);

    void onGroupAddRobot(String groupOpenid, String operatorOpenid);

    void onGroupDelRobot(String groupOpenid);

    void onFatal(String reason);
}
