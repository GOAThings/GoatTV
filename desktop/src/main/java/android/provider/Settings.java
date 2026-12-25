package android.provider;

import android.content.ContentResolver;
import android.content.Context;

/** As definições do sistema que a app do Android lê ou abre. */
public final class Settings {
    private Settings() {}

    public static final String ACTION_MANAGE_OVERLAY_PERMISSION = "android.settings.action.MANAGE_OVERLAY_PERMISSION";
    public static final String ACTION_REQUEST_SCHEDULE_EXACT_ALARM = "android.settings.REQUEST_SCHEDULE_EXACT_ALARM";

    public static boolean canDrawOverlays(Context context) {
        return true;
    }

    public static final class Global {
        public static final String DEVICE_NAME = "device_name";
        public static final String ANIMATOR_DURATION_SCALE = "animator_duration_scale";

        /** O nome do computador não sai daqui: pode ter o da pessoa. */
        public static String getString(ContentResolver resolver, String name) {
            return DEVICE_NAME.equals(name) ? "Windows PC" : null;
        }

        public static float getFloat(ContentResolver resolver, String name, float missing) {
            return missing;
        }
    }
}
