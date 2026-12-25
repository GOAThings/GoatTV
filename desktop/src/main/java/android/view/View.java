package android.view;

import android.content.Context;
import java.util.concurrent.CopyOnWriteArrayList;

/** Um retângulo da janela que não é do Compose: só há a imagem dos canais (ver VideoView). */
public class View {
    public static final int LAYOUT_DIRECTION_LTR = 0;
    public static final int LAYOUT_DIRECTION_RTL = 1;

    /** Avisa quando o tamanho ou o sítio mudam. */
    public interface OnLayoutChangeListener {
        void onLayoutChange(View view, int left, int top, int right, int bottom, int oldLeft, int oldTop, int oldRight, int oldBottom);
    }

    private final Context context;
    private final CopyOnWriteArrayList<OnLayoutChangeListener> listeners = new CopyOnWriteArrayList<>();
    private int left;
    private int top;
    private int right;
    private int bottom;
    private View parent;
    private boolean keepScreenOn;

    public View(Context context) {
        this.context = context;
    }

    public final Context getContext() {
        return context;
    }

    public final int getLeft() {
        return left;
    }

    public final int getTop() {
        return top;
    }

    public final int getWidth() {
        return right - left;
    }

    public final int getHeight() {
        return bottom - top;
    }

    public final Object getParent() {
        return parent;
    }

    protected final void setParent(View parent) {
        this.parent = parent;
    }

    public void layout(int left, int top, int right, int bottom) {
        int l = this.left;
        int t = this.top;
        int r = this.right;
        int b = this.bottom;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        for (OnLayoutChangeListener listener : listeners) listener.onLayoutChange(this, left, top, right, bottom, l, t, r, b);
    }

    public final void addOnLayoutChangeListener(OnLayoutChangeListener listener) {
        listeners.addIfAbsent(listener);
    }

    public final void removeOnLayoutChangeListener(OnLayoutChangeListener listener) {
        listeners.remove(listener);
    }

    public boolean getKeepScreenOn() {
        return keepScreenOn;
    }

    /** O ecrã não se apaga com isto a dar (ver VideoView). */
    public void setKeepScreenOn(boolean keep) {
        keepScreenOn = keep;
    }

    /** Está-se a escrever aqui. */
    public boolean onCheckIsTextEditor() {
        return false;
    }

    /** Um computador não treme. */
    public boolean performHapticFeedback(int kind) {
        return false;
    }
}
