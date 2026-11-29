package com.example.fakemoney;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FakeMoneyClient implements ClientModInitializer {

    public static long balance = 0;
    public static boolean fakeActive = false;

    // linija koja sadrzi samo "$" i broj, npr. "$ 6.2B"
    private static final Pattern MONEY_LINE = Pattern.compile(
            "^[^\\p{L}\\d]*[$\\uE000-\\uF8FF][^\\p{L}\\d]*[\\d.,]+\\s*[KMBTQkmbtq]?\\s*$");
    private static final Pattern NUM = Pattern.compile("[\\d.,]+\\s*[KMBTQkmbtq]?");

    @Override
    public void onInitializeClient() {
        ClientSendMessageEvents.ALLOW_COMMAND.register(FakeMoneyClient::onCommand);
    }

    // ---------- komande ----------
    private static boolean onCommand(String cmd) {
        String[] a = cmd.trim().split("\\s+");
        if (a.length == 0) return true;
        String c = a[0].toLowerCase();

        if (c.equals("bal") && a.length >= 2) {
            if (a[1].equalsIgnoreCase("set") && a.length == 3) {
                Long v = parse(a[2]);
                if (v == null) {
                    msg(Component.literal("Neispravan iznos: " + a[2]).withStyle(ChatFormatting.RED));
                } else {
                    balance = v;
                    fakeActive = true;
                    msg(Component.literal("Balance set to ").append(dollar()).append(Component.literal(format(balance))));
                }
                return false; // ne salji serveru
            }
            if (a[1].equalsIgnoreCase("clear") || a[1].equalsIgnoreCase("reset")) {
                fakeActive = false;
                msg(Component.literal("Fake balance iskljucen."));
                return false;
            }
        }

        if (c.equals("pay") && a.length == 3) {
            Long v = parse(a[2]);
            if (v == null) {
                msg(Component.literal("Neispravan iznos: " + a[2]).withStyle(ChatFormatting.RED));
            } else if (!fakeActive) {
                msg(Component.literal("Prvo postavi balans: /bal set 10b").withStyle(ChatFormatting.RED));
            } else {
                balance = Math.max(0, balance - v);
                msg(Component.literal("You paid " + a[1] + " ").append(dollar()).append(Component.literal(format(v))));
            }
            return false;
        }
        return true; // sve ostale komande idu normalno
    }

    private static MutableComponent dollar() {
        return Component.literal("$").withStyle(ChatFormatting.GREEN);
    }

    private static void msg(Component c) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(c, false);
    }

    // ---------- zamena teksta na scoreboardu ----------
    public static Component rewrite(Component text) {
        if (!fakeActive || text == null) return text;
        if (Minecraft.getInstance().screen != null) return text; // meniji ostaju pravi
        String str = text.getString();
        if (str.length() > 40 || !MONEY_LINE.matcher(str).find()) return text;

        MutableComponent out = Component.empty();
        boolean[] done = {false};
        String fm = format(balance);
        text.visit((style, s) -> {
            if (s.isEmpty()) return Optional.<Boolean>empty();
            String part = s;
            if (!done[0]) {
                Matcher m = NUM.matcher(part);
                if (m.find()) {
                    part = part.substring(0, m.start()) + fm + part.substring(m.end());
                    done[0] = true;
                }
            } else {
                part = part.replaceAll("[\\d.,KMBTQkmbtq]", "");
            }
            if (!part.isEmpty()) out.append(Component.literal(part).setStyle(style));
            return Optional.<Boolean>empty();
        }, Style.EMPTY);
        return done[0] ? out : text;
    }

    public static FormattedCharSequence rewriteOrdered(FormattedCharSequence seq) {
        if (!fakeActive || seq == null) return seq;
        if (Minecraft.getInstance().screen != null) return seq;

        List<Integer> cps = new ArrayList<>();
        List<Style> sts = new ArrayList<>();
        seq.accept((idx, style, cp) -> {
            cps.add(cp);
            sts.add(style);
            return true;
        });
        StringBuilder sb = new StringBuilder();
        for (int cp : cps) sb.appendCodePoint(cp);
        String str = sb.toString();
        if (str.length() > 40 || !MONEY_LINE.matcher(str).find()) return seq;

        int start = -1;
        for (int i = 0; i < cps.size(); i++) {
            if (Character.isDigit(cps.get(i))) { start = i; break; }
        }
        if (start < 0) return seq;
        int end = cps.size();
        while (end > start && "0123456789.,KMBTQkmbtq".indexOf(cps.get(end - 1)) < 0) end--;

        final int s = start;
        final int e = end;
        final String fm = format(balance);
        final Style numStyle = sts.get(start);
        return sink -> {
            int i = 0;
            for (int k = 0; k < s; k++) {
                if (!sink.accept(i++, sts.get(k), cps.get(k))) return false;
            }
            for (int j = 0; j < fm.length(); j++) {
                if (!sink.accept(i++, numStyle, (int) fm.charAt(j))) return false;
            }
            for (int k = e; k < cps.size(); k++) {
                if (!sink.accept(i++, sts.get(k), cps.get(k))) return false;
            }
            return true;
        };
    }

    // ---------- brojevi ----------
    public static Long parse(String in) {
        try {
            String s = in.toLowerCase().replace(",", "").trim();
            BigDecimal mult = BigDecimal.ONE;
            if (!s.isEmpty() && !Character.isDigit(s.charAt(s.length() - 1))) {
                switch (s.charAt(s.length() - 1)) {
                    case 'k' -> mult = BigDecimal.valueOf(1_000L);
                    case 'm' -> mult = BigDecimal.valueOf(1_000_000L);
                    case 'b' -> mult = BigDecimal.valueOf(1_000_000_000L);
                    case 't' -> mult = BigDecimal.valueOf(1_000_000_000_000L);
                    case 'q' -> mult = BigDecimal.valueOf(1_000_000_000_000_000L);
                    default -> { return null; }
                }
                s = s.substring(0, s.length() - 1);
            }
            BigDecimal v = new BigDecimal(s).multiply(mult);
            if (v.signum() < 0 || v.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) return null;
            return v.longValue();
        } catch (Exception ex) {
            return null;
        }
    }

    public static String format(long v) {
        String[] suf = {"", "K", "M", "B", "T", "Q"};
        BigDecimal d = BigDecimal.valueOf(v);
        BigDecimal k = BigDecimal.valueOf(1000);
        int i = 0;
        while (i < suf.length - 1 && d.compareTo(k) >= 0) {
            d = d.divide(k, 4, RoundingMode.DOWN);
            i++;
        }
        d = d.setScale(1, RoundingMode.DOWN).stripTrailingZeros();
        return d.toPlainString() + suf[i];
    }
}
