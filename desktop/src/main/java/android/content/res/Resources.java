package android.content.res;

import android.util.DisplayMetrics;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Os textos e as imagens da app do Android (ver AndroidResources em desktop/build.gradle.kts). Um texto que falte na língua
 * escolhida sai em inglês.
 */
public class Resources {
    /** O número de cada recurso (o do R) e o nome dele: "string/settings", ou o ficheiro de uma imagem. */
    private static final Map<Integer, String> NAMES = lines("ids").stream().map(l -> l.split("\t", 2)).collect(java.util.stream.Collectors.toMap(p -> Integer.parseInt(p[0]), p -> p[1]));
    private static final ConcurrentHashMap<String, Map<String, String>> LANGUAGES = new ConcurrentHashMap<>();

    private final Configuration configuration;
    private final List<Map<String, String>> texts = new ArrayList<>();
    private final Locale locale;

    public Resources(Configuration configuration) {
        this.configuration = configuration;
        this.locale = configuration.locales.isEmpty() ? Locale.getDefault() : configuration.locales.get(0);
        // O Android ainda chama "in" ao indonésio.
        String language = "id".equals(locale.getLanguage()) ? "in" : locale.getLanguage();
        texts.add(language(language + "-r" + ("zh".equals(language) ? "CN" : locale.getCountry())));
        texts.add(language(language));
        if ("pt".equals(language)) texts.add(language("pt-rPT"));
        texts.add(language("en"));
        texts.removeIf(Map::isEmpty);
    }

    public Configuration getConfiguration() {
        return configuration;
    }

    public DisplayMetrics getDisplayMetrics() {
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.densityDpi = configuration.densityDpi;
        metrics.density = configuration.densityDpi / 160f;
        metrics.widthPixels = Math.round(configuration.screenWidthDp * metrics.density);
        metrics.heightPixels = Math.round(configuration.screenHeightDp * metrics.density);
        return metrics;
    }

    public String getString(int id) {
        String name = NAMES.get(id).substring("string/".length());
        String text = find(name);
        if (text == null) throw new IllegalArgumentException("string " + name);
        return text;
    }

    public String getString(int id, Object... args) {
        return String.format(locale, getString(id), args);
    }

    public String getQuantityString(int id, int quantity, Object... args) {
        String name = NAMES.get(id).substring("plurals/".length());
        String text = null;
        // A forma da língua onde o texto está (o inglês, se só houver esse).
        for (Map<String, String> language : texts) {
            text = language.get(name + "#" + Plurals.form(language.get("#language"), quantity));
            if (text == null) text = language.get(name + "#other");
            if (text != null) break;
        }
        if (text == null) throw new IllegalArgumentException("plurals " + name);
        return String.format(locale, text, args);
    }

    private String find(String name) {
        for (Map<String, String> language : texts) {
            String text = language.get(name);
            if (text != null) return text;
        }
        return null;
    }

    /** O ficheiro de uma imagem, de uma letra ou de um som (os que não são textos). */
    public static InputStream open(int id) {
        String file = NAMES.get(id);
        InputStream stream = Resources.class.getResourceAsStream("/res/" + file);
        if (stream == null) throw new IllegalArgumentException(file);
        return stream;
    }

    private static Map<String, String> language(String name) {
        return LANGUAGES.computeIfAbsent(name, n -> {
            HashMap<String, String> all = new HashMap<>();
            for (String line : lines("text/" + n)) {
                int tab = line.indexOf('\t');
                all.put(line.substring(0, tab), plain(line.substring(tab + 1)));
            }
            if (!all.isEmpty()) all.put("#language", n);
            return all;
        });
    }

    private static String plain(String text) {
        if (text.indexOf('\\') < 0) return text;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\\') {
                out.append(c);
                continue;
            }
            char next = text.charAt(++i);
            out.append(next == 'n' ? '\n' : next == 't' ? '\t' : next);
        }
        return out.toString();
    }

    private static List<String> lines(String name) {
        InputStream stream = Resources.class.getResourceAsStream("/res/" + name + ".txt");
        if (stream == null) return List.of();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            return reader.lines().toList();
        } catch (IOException e) {
            throw new IllegalStateException(name, e);
        }
    }
}
