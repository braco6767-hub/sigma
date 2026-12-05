package com.example.fakemoney;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.MutableText;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FakeMoneyClient implements ClientModInitializer {

    public static long balance = 0;
    public static boolean fakeActive = false;   // lazni scoreboard (/bal set, taster C)
    public static boolean fakePayOn = true;     // lazni /pay (taster O)

    private static KeyBinding payKey;
    private static KeyBinding balKey;
    private static KeyBinding hubKey;

    // linija koja sadrzi samo "$" i broj, npr. "$ 6.2B"
    private static final Pattern MONEY_LINE = Pattern.compile(
            "^[^\\p{L}\\d]*[$\\uE000-\\uF8FF][^\\p{L}\\d]*[\\d.,]+\\s*[KMBTQkmbtq]?\\s*$");
    private static final Pattern NUM = Pattern.compile("[\\d.,]+\\s*[KMBTQkmbtq]?");

    @Override
    public void onInitializeClient() {
        KeyBinding.Category cat = KeyBinding.Category.create(Identifier.of("fakemoney", "main"));

        payKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.fakemoney.togglepay", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O, cat));
        balKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.fakemoney.togglebal", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, cat));
        hubKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.fakemoney.hub", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, cat));

        // tasteri rade tiho, bez poruke u chatu
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (payKey.wasPressed()) {
                fakePayOn = !fakePayOn;
            }
            while (balKey.wasPressed()) {
                fakeActive = !fakeActive;
            }
            while (hubKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new HubScreen());
                }
            }
        });

        ClientSendMessageEvents.ALLOW_COMMAND.register(FakeMoneyClient::onCommand);
    }

    // ---------- HUB ----------
    public static class HubScreen extends Screen {

        private KeyBinding listening = null;   // koji taster trenutno menjamo
        private ButtonWidget payBtn, balBtn, payEdit, balEdit;

        public HubScreen() {
            super(Text.literal("FakeMoney Hub"));
        }

        private static Text payLabel() {
            return Text.literal("Fake Pay [" + payKey.getBoundKeyLocalizedText().getString() + "]: "
                    + (fakePayOn ? "ON" : "OFF"));
        }

        private static Text balLabel() {
            return Text.literal("Fake Bal [" + balKey.getBoundKeyLocalizedText().getString() + "]: "
                    + (fakeActive ? "ON" : "OFF"));
        }

        private void refreshLabels() {
            payBtn.setMessage(payLabel());
            balBtn.setMessage(balLabel());
            payEdit.setMessage(Text.literal(listening == payKey ? "Pritisni..." : "Key Bind"));
            balEdit.setMessage(Text.literal(listening == balKey ? "Pritisni..." : "Key Bind"));
        }

        @Override
        protected void init() {
            int h = 20;
            int toggleW = 130;
            int editW = 66;
            int gap = 4;
            int x = this.width / 2 - (toggleW + gap + editW) / 2;
            int y = this.height / 2 - 30;

            payBtn = ButtonWidget.builder(payLabel(), b -> {
                fakePayOn = !fakePayOn;
                refreshLabels();
            }).dimensions(x, y, toggleW, h).build();
            payEdit = ButtonWidget.builder(Text.literal("Key Bind"), b -> {
                listening = payKey;
                refreshLabels();
            }).dimensions(x + toggleW + gap, y, editW, h).build();

            balBtn = ButtonWidget.builder(balLabel(), b -> {
                fakeActive = !fakeActive;
                refreshLabels();
            }).dimensions(x, y + 26, toggleW, h).build();
            balEdit = ButtonWidget.builder(Text.literal("Key Bind"), b -> {
                listening = balKey;
                refreshLabels();
            }).dimensions(x + toggleW + gap, y + 26, editW, h).build();

            ButtonWidget close = ButtonWidget.builder(Text.literal("Zatvori"), b -> this.close())
                    .dimensions(x, y + 60, toggleW + gap + editW, h).build();

            this.addDrawableChild(payBtn);
            this.addDrawableChild(payEdit);
            this.addDrawableChild(balBtn);
            this.addDrawableChild(balEdit);
            this.addDrawableChild(close);
        }

        @Override
        public void render(DrawContext context, int mouseX, int mouseY, float delta) {
            // dok je aktivno "Pritisni...", uhvati prvi pritisnuti taster (Esc se ne vezuje)
            if (listening != null) {
                long handle = MinecraftClient.getInstance().getWindow().getHandle();
                for (int k = GLFW.GLFW_KEY_SPACE; k <= GLFW.GLFW_KEY_LAST; k++) {
                    if (k == GLFW.GLFW_KEY_ESCAPE) continue;
                    if (GLFW.glfwGetKey(handle, k) == GLFW.GLFW_PRESS) {
                        listening.setBoundKey(InputUtil.Type.KEYSYM.createFromCode(k));
                        KeyBinding.updateKeysByCode();
                        MinecraftClient.getInstance().options.write();
                        listening = null;
                        refreshLabels();
                        break;
                    }
                }
            }
            super.render(context, mouseX, mouseY, delta);
            context.drawCenteredTextWithShadow(this.textRenderer, this.title,
                    this.width / 2, this.height / 2 - 52, 0xFFFFFFFF);
        }
    }

    // true kad je otvoren meni (/ah, shop, chest, inventar), ali NE chat
    private static boolean menuOpen() {
        var screen = MinecraftClient.getInstance().currentScreen;
        return screen != null && !(screen instanceof ChatScreen);
    }

    // true ako se tekst trenutno crta iz HUD-a (scoreboard), a ne iz menija (tooltip cene)
    private static boolean fromHud() {
        return StackWalker.getInstance().walk(s -> s.anyMatch(f -> {
            String n = f.getClassName();
            return n.endsWith("class_329") || n.endsWith("InGameHud");
        }));
    }

    // da li ovu liniju treba zameniti lazni balansom
    private static boolean shouldRewrite() {
        if (!menuOpen()) return true;   // bez menija: scoreboard u igri
        return fromHud();               // u meniju: samo scoreboard iza menija, ne cene
    }

    // porez 2%, zaokruzen na gore (npr. 1 -> 1, 100 -> 2)
    private static long tax(long amount) {
        return amount / 50 + (amount % 50 != 0 ? 1 : 0);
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
                    msg(Text.literal("Neispravan iznos: " + a[2]).formatted(Formatting.RED));
                } else {
                    balance = v;
                    fakeActive = true;
                    msg(Text.literal("Balance set to ").append(dollar()).append(Text.literal(format(balance))));
                }
                return false; // ne salji serveru
            }
            if (a[1].equalsIgnoreCase("clear") || a[1].equalsIgnoreCase("reset")) {
                fakeActive = false;
                msg(Text.literal("Fake balance iskljucen."));
                return false;
            }
        }

        if (c.equals("pay") && a.length == 3 && fakePayOn) {
            Long v = parse(a[2]);
            if (v == null) {
                msg(Text.literal("Neispravan iznos: " + a[2]).formatted(Formatting.RED));
            } else if (!fakeActive) {
                msg(Text.literal("Prvo postavi balans: /bal set 10b").formatted(Formatting.RED));
            } else {
                long tax = tax(v);
                balance = Math.max(0, balance - v);
                balance = Math.max(0, balance - tax);

                // chat: sa porezom
                Text chatText = Text.literal("You paid " + a[1] + " ")
                        .append(dollar())
                        .append(Text.literal(" " + format(v) + " "))
                        .append(Text.literal("(+").formatted(Formatting.GRAY))
                        .append(Text.literal("$").formatted(Formatting.GREEN))
                        .append(Text.literal(" " + format(tax) + " tax)").formatted(Formatting.GRAY));
                msg(chatText);

                // sredina ekrana: bez poreza
                Text barText = Text.literal("You paid " + a[1] + " ")
                        .append(dollar())
                        .append(Text.literal(" " + format(v)));
                actionBar(barText);
            }
            return false;
        }
        return true; // sve ostalo (i /pay kad je fake pay iskljucen) ide normalno serveru
    }

    private static MutableText dollar() {
        return Text.literal("$").formatted(Formatting.GREEN);
    }

    // poruka u chatu
    private static void msg(Text t) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(t, false);
    }

    // poruka na sredini ekrana, iznad hotbara
    private static void actionBar(Text t) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(t, true);
    }

    // ---------- zamena teksta (Text) ----------
    public static Text rewrite(Text text) {
        if (!fakeActive || text == null) return text;
        String str = text.getString();
        if (str.length() > 40 || !MONEY_LINE.matcher(str).find()) return text;
        if (!shouldRewrite()) return text;

        MutableText out = Text.empty();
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
            if (!part.isEmpty()) out.append(Text.literal(part).setStyle(style));
            return Optional.<Boolean>empty();
        }, Style.EMPTY);
        return done[0] ? out : text;
    }

    // ---------- zamena teksta (OrderedText) ----------
    public static OrderedText rewriteOrdered(OrderedText seq) {
        if (!fakeActive || seq == null) return seq;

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
        if (!shouldRewrite()) return seq;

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
