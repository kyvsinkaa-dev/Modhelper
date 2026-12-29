package ru.modhelper;

import java.util.*;
import java.util.regex.*;

/** Поиск нарушений. Не зависит от Minecraft. */
public class Detector {
    public record Hit(String point, String reason, String time) {}
    public record Line(String nick, String text) {}
    private record Rule(Hit hit, Pattern pattern) {}
    private record Sent(String text, long at) {}

    /** Формат строки: пункт;причина;срок;regex */
    public static final List<String> DEFAULT_RULES = List.of(
        "2.4;Оскорбление родных;12-24ч;(?:\\bм[ао]ть\\s+(?:тво[юя]|ебал)|тво[юяей]\\s+(?:мам|мат[ьи]|бат|отц)\\S*.{0,20}(?:еб|шлюх|сдох)|\\bмамк[уа]\\s+(?:еб|тво)|\\bmq\\b)",
        "2.5;Угрозы;3-24ч;(?:я\\s+тебя\\s+(?:убью|найду|зарежу)|вычислю\\s+(?:тебя|по)|сдеаноню|задеаноню|солью\\s+твой\\s+(?:адрес|айпи|ip))",
        "2.6;Реклама;12-24ч;(?:discord\\.gg/(?!mixergrief)\\S+|t\\.me/(?!mixergrief)\\S+|\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b|\\b(?:mc|play)\\.(?!mixergrief)[a-z0-9-]+\\.[a-z]{2,})",
        "2.3;Оскорбление администрации/проекта;6-24ч;(?:(?:админ|модер|хелпер|проект|сервер|серв)\\S*\\s+(?:\\S+\\s+)?(?:говнище|дерьм|помойк|долбо|деб[ие]л|пидор|хуйн|мраз))",
        "2.7;18+;2-12ч;(?:\\bпорн|\\bсекс(?:а|ом|у)?\\b|\\bминет|отсос[иу]|\\bдрочи)",
        "2.8;Пропаганда запрещенного;от 6ч;(?:зиг\\s*хайл|хайль\\s+гитлер|купи(?:ть)?\\s+(?:наркот|мефедрон)|\\bкиллся\\b|\\bсдохни)",
        "2.2;Оскорбление;1-6ч;(?:\\bдолбо[её]б|\\bдеб[ие]л|\\bпид[оа]р|\\bпидр\\b|\\bу?ебан\\b|\\bмраз[ьи]|\\bдаун\\b|\\bчмо\\b|\\bгандон|\\bшлюх|\\bуебок|\\bдаунич|(?:ты|он|она)\\s+(?:\\S+\\s+)?(?:хуйло|тварь|сука|урод))",
        "2.10;Попрошайничество;30м-6ч;(?:^|\\s)(?:дай(?:те)?|подайте|подари(?:те)?|скинь(?:те)?|задонат(?:ь|ьте|ите)|кинь(?:те)?)(?=\\s).{0,30}?(?:пж|плиз|плз|пожалуйста|деньг|денег|монет|ресы|ресов|ресурс|алмаз|незерит|донат|привилег|кит\\b|брон[юь]|меч)");

    private final List<Rule> rules = new ArrayList<>();
    private final Map<String, Deque<Sent>> history = new HashMap<>();
    private static final Pattern CHAT = Pattern.compile(
        "^(?:.*?[\\s\\]\\|<])??([A-Za-z0-9_]{3,16})(?:\\s*\\[[^\\]]*\\])?\\s*[:»➥>→⇨➜➤›≫▶⮚]\\s+(.+)$");

    public Detector(List<String> lines) {
        for (String s : lines) {
            if (s.isBlank() || s.startsWith("#")) continue;
            String[] p = s.split(";", 4);
            if (p.length < 4) continue;
            try {
                rules.add(new Rule(new Hit(p[0], p[1], p[2]), Pattern.compile("(?iU)" + p[3])));
            } catch (PatternSyntaxException ignored) {}
        }
    }

    public static Line parse(String raw) {
        Matcher m = CHAT.matcher(raw);
        return m.matches() ? new Line(m.group(1), m.group(2)) : null;
    }

    /** Замена латинских двойников в словах со смешанным алфавитом. */
    static String normalize(String s) {
        StringBuilder out = new StringBuilder();
        for (String w : s.toLowerCase().replace('ё', 'е').split(" ")) {
            if (w.matches(".*[а-я].*")) {
                String from = "aeopcxykbm3@0", to = "аеорсхукьмзао";
                for (int i = 0; i < from.length(); i++) w = w.replace(from.charAt(i), to.charAt(i));
            }
            out.append(w).append(' ');
        }
        return out.toString().trim();
    }

    public Hit check(String nick, String text, long now) {
        Deque<Sent> d = history.computeIfAbsent(nick, k -> new ArrayDeque<>());
        String key = text.toLowerCase().trim();
        d.addLast(new Sent(key, now));
        while (!d.isEmpty() && (now - d.peekFirst().at() > 30_000 || d.size() > 10)) d.removeFirst();

        String norm = normalize(text);
        for (Rule r : rules)
            if (r.pattern().matcher(norm).find() || r.pattern().matcher(text).find()) return r.hit();

        if (d.stream().filter(x -> x.text().equals(key)).count() >= 3) return flood("Флуд (повторы)");
        if (key.matches(".*([^0-9\\s])\\1{7,}.*")) return flood("Флуд (набор символов)");
        long letters = text.chars().filter(Character::isLetter).count();
        long upper = text.chars().filter(Character::isUpperCase).count();
        if (letters >= 10 && upper * 10 >= letters * 7) return flood("Капс");
        return null;
    }

    private static Hit flood(String reason) { return new Hit("2.1", reason, "10м-3ч"); }
}
