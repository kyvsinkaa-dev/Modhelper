package ru.modhelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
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

    @Override
    public void onInitializeClient() {
        detector = new Detector(loadRules());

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
