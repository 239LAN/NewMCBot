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
 * AppID + AppSecret 换取 access_token，提前 60 秒刷新。
 */
public final class AccessTokenManager {

    private static final MediaType JSON = MediaType.parse("application/json");
    private static final String TOKEN_URL = "https://bots.qq.com/app/getAppAccessToken";

    private final OkHttpClient http;
    private final String appId;
    private final String appSecret;

    private volatile String token;
    private volatile long expiresAt;

    public AccessTokenManager(OkHttpClient http, String appId, String appSecret) {
        this.http = http;
        this.appId = appId;
        this.appSecret = appSecret;
    }

    public String getToken() throws IOException {
        String cached = token;
        if (cached != null && System.currentTimeMillis() < expiresAt - 60_000L) {
            return cached;
        }
        synchronized (this) {
            cached = token;
            if (cached != null && System.currentTimeMillis() < expiresAt - 60_000L) {
                return cached;
            }
            JsonObject body = new JsonObject();
            body.addProperty("appId", appId);
            body.addProperty("clientSecret", appSecret);

            Request request = new Request.Builder()
                    .url(TOKEN_URL)
                    .post(RequestBody.create(body.toString(), JSON))
                    .build();

            try (Response response = http.newCall(request).execute()) {
                String text = response.body() == null ? "" : response.body().string();
                if (!response.isSuccessful()) {
                    throw new IOException("HTTP " + response.code() + ": " + text);
                }
                JsonObject json = JsonParser.parseString(text).getAsJsonObject();
                if (json.has("code") && Json.longValue(json, "code", 0) != 0) {
                    throw new IOException("获取 access_token 失败: " + text);
                }
                String accessToken = Json.str(json, "access_token");
                if (accessToken == null || accessToken.isBlank()) {
                    throw new IOException("access_token 为空: " + text);
                }
                long expiresIn = Json.longValue(json, "expires_in", 7200L);
                this.token = accessToken;
                this.expiresAt = System.currentTimeMillis() + expiresIn * 1000L;
                return accessToken;
            }
        }
    }

    public void invalidate() {
        token = null;
        expiresAt = 0L;
    }
}
