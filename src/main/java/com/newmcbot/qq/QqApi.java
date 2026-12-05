package com.newmcbot.qq;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.IOException;

/**
 * QQ 机器人 OpenAPI。
 */
public final class QqApi {

    private static final MediaType JSON = MediaType.parse("application/json");

    private final OkHttpClient http;
    private final AccessTokenManager tokens;
    private final String baseUrl;

    private volatile String gatewayUrl;

    public QqApi(OkHttpClient http, AccessTokenManager tokens, boolean sandbox) {
        this.http = http;
        this.tokens = tokens;
        this.baseUrl = sandbox ? "https://sandbox.api.sgroup.qq.com" : "https://api.bot.qq.com";
    }

    public String baseUrl() {
        return baseUrl;
    }

    /**
     * 网关地址缓存；连接失败时会由 GatewayClient 调 invalidateGateway 重取。
     */
    public String getGatewayUrl() throws IOException {
        String cached = gatewayUrl;
        if (cached != null) {
            return cached;
        }
        JsonObject json = get("/gateway");
        String url = Json.str(json, "url");
        if (url == null || url.isBlank()) {
            throw new IOException("gateway 响应缺少 url: " + json);
        }
        gatewayUrl = url;
        return url;
    }

    public void invalidateGateway() {
        gatewayUrl = null;
    }

    public JsonObject getBotInfo() throws IOException {
        return get("/users/@me");
    }

    public boolean sendGroupMessage(String groupOpenid, String content, String messageId, int msgSeq) {
        JsonObject body = new JsonObject();
        body.addProperty("content", content);
        body.addProperty("msg_type", 0);
        body.addProperty("msg_id", messageId);
        body.addProperty("msg_seq", msgSeq);
        try {
            post("/v2/groups/" + groupOpenid + "/messages", body);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private JsonObject get(String path) throws IOException {
        Request request = new Request.Builder()
                .url(baseUrl + path)
                .header("Authorization", "QQBot " + tokens.getToken())
                .get()
                .build();
        return execute(request);
    }

    private JsonObject post(String path, JsonObject body) throws IOException {
        Request request = new Request.Builder()
                .url(baseUrl + path)
                .header("Authorization", "QQBot " + tokens.getToken())
                .post(RequestBody.create(body.toString(), JSON))
                .build();
        return execute(request);
    }

    private JsonObject execute(Request request) throws IOException {
        try (Response response = http.newCall(request).execute()) {
            String text = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code() + " " + text);
            }
            if (text.isBlank()) {
                return new JsonObject();
            }
            return JsonParser.parseString(text).getAsJsonObject();
        }
    }
}
