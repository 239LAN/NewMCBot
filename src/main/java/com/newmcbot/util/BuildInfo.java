package com.newmcbot.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * 构建信息：由 build.sh 在打包前写入 build.properties。
 */
public final class BuildInfo {

    public static final String AUTHOR = "239LAN_";
    public static final String REPO = "https://github.com/239LAN/NewMCBot";
    public static final String LICENSE = "AGPL-3.0";

    private static final String VERSION;
    private static final String BUILD_DATE;
    private static final String BUILD_TIME;
    private static final String COMMIT;

    static {
        Properties props = new Properties();
        try (InputStream in = BuildInfo.class.getResourceAsStream("/build.properties")) {
            if (in != null) {
                props.load(in);
            }
        } catch (IOException ignored) {
            // 使用默认值
        }
        VERSION = value(props, "version", "1.0.0");
        BUILD_DATE = value(props, "build.date", "dev");
        BUILD_TIME = value(props, "build.time", "");
        COMMIT = value(props, "git.commit", "unknown");
    }

    private BuildInfo() {
    }

    private static String value(Properties props, String key, String def) {
        String value = props.getProperty(key);
        return value == null || value.isBlank() ? def : value.trim();
    }

    public static String version() {
        return VERSION;
    }

    public static String buildStamp() {
        return BUILD_TIME.isBlank() ? BUILD_DATE : BUILD_DATE + " " + BUILD_TIME;
    }

    public static String commit() {
        return COMMIT;
    }

    public static String commitShort() {
        return COMMIT.length() > 7 ? COMMIT.substring(0, 7) : COMMIT;
    }

    public static String repo() {
        return REPO;
    }

    public static String author() {
        return AUTHOR;
    }

    public static String license() {
        return LICENSE;
    }
}
