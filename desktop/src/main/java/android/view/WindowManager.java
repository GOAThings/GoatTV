package android.view;

import android.graphics.Rect;

/** O ecrã inteiro, para quem pergunta se isto é um tablet; aqui responde-o a janela (ver LocalConfiguration). */
public abstract class WindowManager {
    public abstract WindowMetrics getMaximumWindowMetrics();

    public abstract Display getDefaultDisplay();

    public static final class WindowMetrics {
        private final Rect bounds;

        public WindowMetrics(Rect bounds) {
            this.bounds = bounds;
        }

        public Rect getBounds() {
            return bounds;
        }
    }
}
