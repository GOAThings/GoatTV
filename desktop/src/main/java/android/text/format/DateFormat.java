package android.text.format;

import android.content.Context;
import java.time.chrono.IsoChronology;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Locale;

/** As datas e as horas como se escrevem em cada língua. */
public final class DateFormat {
    private DateFormat() {}

    /** O padrão para as partes de [skeleton] ("EEEd": o dia da semana e o do mês) na ordem da língua. */
    public static String getBestDateTimePattern(Locale locale, String skeleton) {
        return DateTimeFormatterBuilder.getLocalizedDateTimePattern(skeleton, IsoChronology.INSTANCE, locale);
    }

    /** O relógio do Windows é de 24 horas? */
    public static boolean is24HourFormat(Context context) {
        String pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, java.time.format.FormatStyle.SHORT, IsoChronology.INSTANCE, Locale.getDefault(Locale.Category.FORMAT));
        return pattern.indexOf('H') >= 0 || pattern.indexOf('k') >= 0;
    }
}
