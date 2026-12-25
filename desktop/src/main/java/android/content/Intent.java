package android.content;

import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import java.util.ArrayList;

/** Um pedido ao sistema (ver Context.startActivity). */
public class Intent {
    public static final String ACTION_VIEW = "android.intent.action.VIEW";
    public static final String ACTION_SEND = "android.intent.action.SEND";
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000;

    private final String action;
    private Uri data;
    private final Bundle extras = new Bundle();

    public Intent(String action) {
        this(action, null);
    }

    public Intent(String action, Uri data) {
        this.action = action;
        this.data = data;
    }

    public Intent(Intent from) {
        this(from.action, from.data);
    }

    public String getAction() {
        return action;
    }

    public Uri getData() {
        return data;
    }

    public Intent setData(Uri data) {
        this.data = data;
        return this;
    }

    public Intent addFlags(int flags) {
        return this;
    }

    public Intent putExtra(String name, String value) {
        extras.put(name, value);
        return this;
    }

    public Intent putExtra(String name, int value) {
        extras.put(name, value);
        return this;
    }

    public Intent putExtra(String name, boolean value) {
        extras.put(name, value);
        return this;
    }

    @SuppressWarnings("unchecked")
    public ArrayList<String> getStringArrayListExtra(String name) {
        return (ArrayList<String>) extras.get(name);
    }

    /** O Windows não tem as páginas do Android (a voz, as autorizações): nunca há quem as abra. */
    public Object resolveActivity(PackageManager packages) {
        return null;
    }
}
