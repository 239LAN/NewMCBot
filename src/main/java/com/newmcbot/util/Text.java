package com.newmcbot.util;

import java.util.Locale;

public final class Text {

    private Text() {
    }

    /**
     * 统一空白：全角空格转半角、合并连续空白、去首尾。
     */
    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String s = input.replace('\u3000', ' ').replace('\u00A0', ' ');
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    /**
     * 消息文本清洗：在 normalize 基础上移除可能残留的 @ 标记。
     */
    public static String cleanCommand(String input) {
        String s = normalize(input);
        s = s.replaceAll("<@!?[A-Za-z0-9]+>", "").trim();
        // 兜底：部分场景 content 可能仍带 "@机器人名 " 前缀
        if (s.startsWith("@")) {
            int space = s.indexOf(' ');
            s = space > 0 ? s.substring(space + 1).trim() : "";
        }
        return s;
    }

    public static String lower(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT);
    }

    public static String trimTo(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    public static String shortOpenid(String openid) {
        if (openid == null || openid.isEmpty()) {
            return "?";
        }
        return openid.length() <= 8 ? openid : openid.substring(0, 8) + "…";
    }

    public static boolean isValidPlayerName(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{3,16}");
    }
}
