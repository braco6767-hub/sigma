package com.example.fakemoney;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;

/**
 * FakeMoney - CLIENT-SIDE ONLY.
 * Nista se ne salje serveru. Vidis samo ti, na svom ekranu.
 *
 *   /bal            -> prikaze lazni balans u chatu
 *   /bal set 10b    -> postavi lazni balans (k, m, b, t, q)
 *   /set bal 10b    -> isto kao /bal set 10b
 *   /pay Nuti3 300m -> prikaze "You paid Nuti3 $300M" i skine sa laznog balansa
 *   /bal reset      -> vrati pravi balans
 *   N               -> ukljuci/iskljuci HUD sa balansom (gore levo)
 */
public class FakeMoneyClient implements ClientModInitializer {

    private static long balance = 0;
    private static boolean hudVisible = false;
    /** true nakon /bal set - tada se sidebar na Donut-u zamenjuje laznim balansom */
    public static boolean fakeActive = false;
    public static boolean debug = false;
    private static final Set<String> seen = new HashSet<>();
    private static final Pattern MONEY_LINE = Pattern.compile("^[^\\p{L}\\d]*[$\\uE000-\\uF8FF][^\\p{L}\\d]*[\\d.,]+\\s*[KMBTQkmbtq]?\\s*$");
    private static final Pattern NUM = Pattern.compile("[\\d.,]+\\s*[KMBTQkmbtq]?");
    private static KeyBinding toggleKey;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.fakemoney.toggle",
                GLFW.GLFW_KEY_N,
                KeyBinding.Category.create(Identifier.of("fakemoney", "main"))
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                hudVisible = !hudVisible;
            }
        });

        // HUD: lazni balans gore levo
        HudElementRegistry.attachElementAfter(
                VanillaHudElements.CHAT,
                Identifier.of("fakemoney", "hud"),
                (context, tickCounter) -> {
                    if (!hudVisible) return;
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc.options.hudHidden) return;
                    context.drawTextWithShadow(mc.textRenderer,
                            "Balance: $" + format(balance), 6, 6, 0xFF55FF55);
                });

        // Presretanje komandi - ne idu na server (return false = otkazano)
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            String[] a = command.trim().split("\\s+");
            if (a.length == 0) return true;
            // /set bal <iznos> radi isto kao /bal set <iznos>
            if (a.length >= 3 && a[0].equalsIgnoreCase("set") && a[1].equalsIgnoreCase("bal")) {
                a = new String[]{"bal", "set", a[2]};
            }
            String cmd = a[0].toLowerCase();

            // /fm debug -> ispisuje tekstove sa $ ili specijalnim znakom (za podesavanje)
            if (cmd.equals("fm") && a.length >= 2 && a[1].equalsIgnoreCase("debug")) {
                debug = !debug; seen.clear();
                msg(Text.literal("FakeMoney debug: " + debug).formatted(Formatting.YELLOW));
                return false;
            }

            // /bal reset -> vrati pravi balans na sidebar-u
            if ((cmd.equals("bal") || cmd.equals("balance")) && a.length >= 2 && a[1].equalsIgnoreCase("reset")) {
                fakeActive = false;
                msg(Text.literal("Fake balance iskljucen.").formatted(Formatting.GRAY));
                return false;
            }

            // /bal, /bal set <iznos>
            if (cmd.equals("bal") || cmd.equals("balance")) {
                if (a.length >= 3 && a[1].equalsIgnoreCase("set")) {
                    Long v = parse(a[2]);
                    if (v == null) { msg(Text.literal("Neispravan iznos: " + a[2]).formatted(Formatting.RED)); return false; }
                    balance = v;
                    fakeActive = true;
                    msg(Text.literal("Balance set to ").formatted(Formatting.GRAY)
                            .append(dollar()).append(Text.literal(format(balance)).formatted(Formatting.WHITE)));
                    return false;
                }
                if (a.length == 1) {
                    msg(Text.literal("Balance: ").formatted(Formatting.GRAY)
                            .append(dollar()).append(Text.literal(format(balance)).formatted(Formatting.WHITE)));
                    return false;
                }
                return true;
            }

            // /pay <igrac> <iznos>  -> lazno, ne salje se serveru
            if (cmd.equals("pay") && a.length >= 3) {
                Long v = parse(a[2]);
                if (v == null) { msg(Text.literal("Neispravan iznos: " + a[2]).formatted(Formatting.RED)); return false; }
                balance = Math.max(0, balance - v);
                fakeActive = true;
                // chat poruka
                msg(Text.literal("You paid ").formatted(Formatting.WHITE)
                        .append(Text.literal(a[1]).formatted(Formatting.WHITE))
                        .append(Text.literal(" "))
                        .append(dollar())
                        .append(Text.literal(format(v)).formatted(Formatting.WHITE)));
                // poruka iznad hotbara (sredina ekrana)
                actionBar(Text.literal("You paid ").formatted(Formatting.WHITE)
                        .append(Text.literal(a[1]).formatted(Formatting.WHITE))
                        .append(Text.literal(" "))
                        .append(dollar())
                        .append(Text.literal(" " + format(v)).formatted(Formatting.WHITE)));
                return false;
            }
            return true;
        });
    }

    /** Poziva se iz mixina za svaki Text koji se crta. Menja samo liniju sa novcem u sidebar-u. */
    public static Text rewrite(Text text) {
        String str = text.getString();
        if (debug && str.matches(".*\\d.*") && str.codePoints().anyMatch(c -> c == '$' || (c >= 0xE000 && c <= 0xF8FF))
                && seen.add(str) && seen.size() < 15) {
            StringBuilder cp = new StringBuilder();
            str.codePoints().forEach(c -> cp.append(String.format("U+%04X ", c)));
            msg(Text.literal("[FM] '" + str + "' -> " + cp).formatted(Formatting.YELLOW));
        }
        boolean moneyLine = MONEY_LINE.matcher(str).matches();
        // dok lazni balans nije aktivan, prati PRAVI balans sa sidebara (da /pay ima od cega da oduzme)
        if (moneyLine && !fakeActive) {
            Matcher nm = NUM.matcher(str);
            if (nm.find()) {
                Long real = parse(nm.group().replaceAll("\\s", ""));
                if (real != null) balance = real;
            }
        }
        if (!fakeActive || !moneyLine) return text;

        MutableText out = Text.empty();
        boolean[] done = {false};
        text.visit((style, part) -> {
            boolean hasDigit = part.chars().anyMatch(Character::isDigit);
            if (!done[0] && hasDigit) {
                out.append(Text.literal(NUM.matcher(part).replaceFirst(Matcher.quoteReplacement(format(balance)))).setStyle(style));
                done[0] = true;
            } else if (done[0] && part.trim().matches("[KMBTQkmbtq]?")) {
                // visak od starog broja (npr. odvojeno slovo M) - preskoci
            } else {
                out.append(Text.literal(part).setStyle(style));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }

    /** Isto kao rewrite, ali za tekst koji se crta kao OrderedText (drugi nacin crtanja). */
    public static net.minecraft.text.OrderedText rewriteOrdered(net.minecraft.text.OrderedText ot) {
        StringBuilder all = new StringBuilder();
        ot.accept((i, st, cp) -> { all.appendCodePoint(cp); return true; });
        if (!debug && !MONEY_LINE.matcher(all.toString()).matches()) return ot;

        MutableText built = Text.empty();
        StringBuilder sb = new StringBuilder();
        Style[] last = {null};
        ot.accept((i, st, cp) -> {
            if (last[0] != null && !last[0].equals(st)) {
                built.append(Text.literal(sb.toString()).setStyle(last[0]));
                sb.setLength(0);
            }
            last[0] = st;
            sb.appendCodePoint(cp);
            return true;
        });
        if (last[0] != null) built.append(Text.literal(sb.toString()).setStyle(last[0]));
        Text result = rewrite(built);
        return result == built ? ot : result.asOrderedText();
    }

    private static Text dollar() {
        return Text.literal("$").formatted(Formatting.GREEN);
    }

    private static void actionBar(Text t) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(t, true);
    }

    private static void msg(Text t) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(t, false);
    }

    /** Parsira 1000, 1k, 1.5m, 10b, 2t, 1q */
    static Long parse(String s) {
        try {
            s = s.toLowerCase().replace(",", "").replace("$", "");
            BigDecimal mult = BigDecimal.ONE;
            char last = s.charAt(s.length() - 1);
            switch (last) {
                case 'k' -> mult = BigDecimal.valueOf(1_000L);
                case 'm' -> mult = BigDecimal.valueOf(1_000_000L);
                case 'b' -> mult = BigDecimal.valueOf(1_000_000_000L);
                case 't' -> mult = BigDecimal.valueOf(1_000_000_000_000L);
                case 'q' -> mult = BigDecimal.valueOf(1_000_000_000_000_000L);
                default -> { }
            }
            if (!Character.isDigit(last) && last != '.') s = s.substring(0, s.length() - 1);
            BigDecimal r = new BigDecimal(s).multiply(mult);
            if (r.signum() < 0 || r.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) return null;
            return r.longValue();
        } catch (Exception e) {
            return null;
        }
    }

    /** 300000000 -> 300M, 1500000000 -> 1.5B */
    static String format(long v) {
        String[] suf = {"", "K", "M", "B", "T", "Q"};
        BigDecimal x = BigDecimal.valueOf(v);
        int i = 0;
        while (x.compareTo(BigDecimal.valueOf(1000)) >= 0 && i < suf.length - 1) {
            x = x.divide(BigDecimal.valueOf(1000), 4, RoundingMode.DOWN);
            i++;
        }
        String s = x.setScale(2, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
        return s + suf[i];
    }
}
