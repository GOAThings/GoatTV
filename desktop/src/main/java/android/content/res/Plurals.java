package android.content.res;

/** Que forma do plural pede um número em cada língua da app (as regras do CLDR, para números inteiros). */
final class Plurals {
    private Plurals() {}

    static String form(String language, int n) {
        int ten = n % 10;
        int hundred = n % 100;
        return switch (language.length() > 2 ? language.substring(0, 2) : language) {
            case "in", "ja", "ko", "zh" -> "other";
            case "fr", "hi" -> n == 0 || n == 1 ? "one" : "other";
            case "pt" -> n == 1 || (n == 0 && !language.endsWith("PT")) ? "one" : "other";
            case "ro" -> n == 1 ? "one" : n == 0 || (hundred >= 1 && hundred <= 19) ? "few" : "other";
            case "pl" -> n == 1 ? "one" : ten >= 2 && ten <= 4 && (hundred < 12 || hundred > 14) ? "few" : "many";
            case "ru", "uk" -> ten == 1 && hundred != 11 ? "one" : ten >= 2 && ten <= 4 && (hundred < 12 || hundred > 14) ? "few" : "many";
            case "ar" -> n == 0 ? "zero" : n == 1 ? "one" : n == 2 ? "two" : hundred >= 3 && hundred <= 10 ? "few" : hundred >= 11 ? "many" : "other";
            default -> n == 1 ? "one" : "other";
        };
    }
}
