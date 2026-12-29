package ru.modhelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import java.util.ArrayDeque;
import java.util.Deque;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.ScreenshotRecorder;
import org.lwjgl.glfw.GLFW;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.*;
import net.minecraft.util.Formatting;

public class ModHelper implements ClientModInitializer {
    // Можно добавить срок и причину: "/push {nick} {time} {reason}"
    private static final String COMMAND = "/push {nick}";
    private Detector detector;
    private KeyBinding muteKey;
    /** Последние обнаруженные нарушения, самое новое первым. */
    private final Deque<PendingHit> pending = new ArrayDeque<>();
    private record PendingHit(String nick, String command, Detector.Hit hit) {}

    @Override
    public void onInitializeClient() {
        detector = new Detector(loadRules());

        // Клавиша настраивается в Настройки -> Управление -> Клавиши управления -> ModHelper
        muteKey = net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.modhelper.mute", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.modhelper"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (muteKey.wasPressed()) pushLatest(client);
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> mc.send(() -> {
            if (mc.player != null) mc.player.sendMessage(
                    Text.literal("[ModHelper] мод включён").formatted(Formatting.GREEN), false);
        }));

        // Чат от плагинов сервера (системные сообщения)
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            Detector.Line line = Detector.parse(Formatting.strip(message.getString()));
            if (line != null) handle(line.nick(), line.text());
        });

        // Обычный подписанный чат
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, time) -> {
            if (sender == null) return;
            String text = signed != null ? signed.getSignedContent() : message.getString();
            handle(sender.getName(), text);
        });
    }

    private void handle(String nick, String text) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (nick.equalsIgnoreCase(client.getSession().getUsername())) return;
        Detector.Hit hit = detector.check(nick, text, System.currentTimeMillis());
        if (hit == null) return;

        String command = COMMAND.replace("{nick}", nick)
                .replace("{time}", hit.time()).replace("{reason}", hit.point());
        pending.addFirst(new PendingHit(nick, command, hit));
        while (pending.size() > 5) pending.removeLast();
        saveViolationScreenshot(client, nick, hit);

        MutableText button = Text.literal(" [ЗАМУТИТЬ]").styled(s -> s
                .withColor(Formatting.GREEN).withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Text.literal(command + "\nп. " + hit.point() + " " + hit.reason()))));

        MutableText alert = Text.literal("⚠ ").formatted(Formatting.RED)
                .append(Text.literal(nick).formatted(Formatting.YELLOW, Formatting.BOLD))
                .append(Text.literal(": " + text).formatted(Formatting.RED, Formatting.UNDERLINE))
                .append(Text.literal("\n  п. " + hit.point() + " " + hit.reason() + " (" + hit.time() + ")")
                        .formatted(Formatting.GRAY))
                .append(button);

        // Отложенно, чтобы метка появилась под самим сообщением
        client.send(() -> {
            if (client.player != null) client.player.sendMessage(alert, false);
        });
    }

    /** По нажатию клавиши подставляет в чат команду на последнее найденное нарушение. */
    private void pushLatest(MinecraftClient client) {
        if (pending.isEmpty() || client.player == null) return;
        PendingHit p = pending.peekFirst();
        client.setScreen(new net.minecraft.client.gui.screen.ChatScreen(p.command()));
    }

    /** Скриншот чата сразу при обнаружении нарушения, для доказательства. */
    private void saveViolationScreenshot(MinecraftClient client, String nick, Detector.Hit hit) {
        try {
            Path dir = FabricLoader.getInstance().getGameDir().resolve("modhelper-screens");
            Files.createDirectories(dir);
            String name = (System.currentTimeMillis() + "_" + nick + "_" + hit.point())
                    .replaceAll("[^A-Za-z0-9_.-]", "_") + ".png";
            if (client.getFramebuffer() != null) {
                ScreenshotRecorder.saveScreenshot(dir.toFile(), name, client.getFramebuffer(), text -> {});
            }
        } catch (IOException ignored) {}
    }

    private static List<String> loadRules() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("modhelper-rules-v4.txt");
        try {
            if (Files.notExists(file)) Files.write(file, Detector.DEFAULT_RULES, StandardCharsets.UTF_8);
            return Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return Detector.DEFAULT_RULES;
        }
    }
}
