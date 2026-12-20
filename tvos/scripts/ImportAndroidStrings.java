import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The same as import-android-strings.py, for machines without Python (any JDK 11+ runs it as is):
 *
 *   java tvos/scripts/ImportAndroidStrings.java app/src/main/res
 *
 * Writes tvos/GoatTV/Resources/android_strings.json byte for byte as the Python script does
 * (keys sorted by code point, no ASCII escaping, compact separators).
 */
public class ImportAndroidStrings {
    private static final Map<String, String> LANGS = new LinkedHashMap<>();
    static {
        LANGS.put("values", "en"); LANGS.put("values-es", "es"); LANGS.put("values-pt-rPT", "pt-PT");
        LANGS.put("values-pt-rBR", "pt-BR"); LANGS.put("values-fr", "fr"); LANGS.put("values-de", "de");
        LANGS.put("values-it", "it"); LANGS.put("values-ru", "ru"); LANGS.put("values-tr", "tr");
        LANGS.put("values-in", "id"); LANGS.put("values-hi", "hi"); LANGS.put("values-ar", "ar");
        LANGS.put("values-zh-rCN", "zh-CN"); LANGS.put("values-ja", "ja"); LANGS.put("values-ko", "ko");
        LANGS.put("values-pl", "pl"); LANGS.put("values-nl", "nl"); LANGS.put("values-ro", "ro");
        LANGS.put("values-uk", "uk"); LANGS.put("values-el", "el"); LANGS.put("values-sv", "sv");
    }

    private static final Pattern STRING = Pattern.compile("<string name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);
    private static final Pattern PLURALS = Pattern.compile("<plurals name=\"([a-z0-9_]+)\">(.*?)</plurals>", Pattern.DOTALL);
    private static final Pattern ITEM = Pattern.compile("<item quantity=\"([a-z]+)\">(.*?)</item>", Pattern.DOTALL);
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);");

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("usage: java ImportAndroidStrings.java <GoatTV Android res folder>");
            System.exit(2);
        }
        Path res = Path.of(args[0]);
        // Sorted by code point, like Python's sort_keys (String.compareTo compares UTF-16 units: the same for these keys).
        Map<String, Map<String, String>> out = new TreeMap<>();
        for (Map.Entry<String, String> e : LANGS.entrySet()) {
            String xml = Files.readString(res.resolve(e.getKey()).resolve("strings_ui.xml"), StandardCharsets.UTF_8);
            Map<String, String> texts = new TreeMap<>();
            Matcher m = STRING.matcher(xml);
            while (m.find()) texts.put(m.group(1), clean(m.group(2)));
            Matcher p = PLURALS.matcher(xml);
            while (p.find()) {
                Matcher q = ITEM.matcher(p.group(2));
                while (q.find()) texts.put(p.group(1) + "_" + q.group(1), clean(q.group(2)));
            }
            out.put(e.getValue(), texts);
        }
        StringBuilder json = new StringBuilder("{");
        boolean firstLang = true;
        for (Map.Entry<String, Map<String, String>> lang : out.entrySet()) {
            if (!firstLang) json.append(',');
            firstLang = false;
            quote(json, lang.getKey()).append(":{");
            boolean first = true;
            for (Map.Entry<String, String> t : lang.getValue().entrySet()) {
                if (!first) json.append(',');
                first = false;
                quote(json, t.getKey()).append(':');
                quote(json, t.getValue());
            }
            json.append('}');
        }
        json.append('}');
        // res is app/src/main/res: the repository root is four folders up.
        Path dest = res.toAbsolutePath().resolve("../../../../tvos/GoatTV/Resources/android_strings.json").normalize();
        Files.writeString(dest, json.toString(), StandardCharsets.UTF_8);
        System.out.println(out.size() + " languages, " + out.get("en").size() + " texts");
    }

    private static String clean(String text) {
        text = text.strip();
        if (text.startsWith("\"") && text.endsWith("\"") && text.length() >= 2) text = text.substring(1, text.length() - 1);
        text = text.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n").replace("\\@", "@").replace("\\?", "?");
        text = unescape(text);
        text = text.replaceAll("%(\\d+)\\$[sd]", "%$1\\$@");
        text = text.replaceAll("%[sd]", "%@");
        return text;
    }

    /** The entities strings_ui.xml uses (Python's html.unescape knows more; these files have only these). */
    private static String unescape(String text) {
        Matcher m = ENTITY.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String rep;
            if (name.startsWith("#x") || name.startsWith("#X")) rep = new String(Character.toChars(Integer.parseInt(name.substring(2), 16)));
            else if (name.startsWith("#")) rep = new String(Character.toChars(Integer.parseInt(name.substring(1))));
            else rep = switch (name) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                case "nbsp" -> " ";
                default -> m.group(0);
            };
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** json.dumps(ensure_ascii=False): only the quote, the backslash and control characters are escaped. */
    private static StringBuilder quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"');
    }
}
