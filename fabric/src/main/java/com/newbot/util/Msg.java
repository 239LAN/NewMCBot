package com.newbot.util;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/**
 * 把插件原有的 § 颜色码文本转成 Component，控制台输出时不会带格式符。
 */
public final class Msg {

    private Msg() {
    }

    public static void send(CommandSourceStack source, String legacyText) {
        source.sendSuccess(() -> parse(legacyText), false);
    }

    public static Component parse(String text) {
        MutableComponent root = Component.empty();
        if (text == null || text.isEmpty()) {
            return root;
        }
        Style style = Style.EMPTY;
        StringBuilder buffer = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (current == '§' && i + 1 < text.length()) {
                if (!buffer.isEmpty()) {
                    root.append(Component.literal(buffer.toString()).withStyle(style));
                    buffer.setLength(0);
                }
                style = apply(style, Character.toLowerCase(text.charAt(++i)));
            } else {
                buffer.append(current);
            }
        }
        if (!buffer.isEmpty()) {
            root.append(Component.literal(buffer.toString()).withStyle(style));
        }
        return root;
    }

    private static Style apply(Style style, char code) {
        if (code >= '0' && code <= '9') {
            return Style.EMPTY.withColor(ChatFormatting.values()[code - '0']);
        }
        if (code >= 'a' && code <= 'f') {
            return Style.EMPTY.withColor(ChatFormatting.values()[code - 'a' + 10]);
        }
        return switch (code) {
            case 'k' -> style.withObfuscated(true);
            case 'l' -> style.withBold(true);
            case 'm' -> style.withStrikethrough(true);
            case 'n' -> style.withUnderlined(true);
            case 'o' -> style.withItalic(true);
            case 'r' -> Style.EMPTY;
            default -> style;
        };
    }
}
