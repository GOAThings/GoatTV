package android.view;

import android.content.Context;
import android.graphics.Rect;
import java.util.concurrent.CopyOnWriteArrayList;

/** A vista onde um canal desenha a imagem. Tem a superfície enquanto está no ecrã (ver VideoView). */
public class SurfaceView extends View {
    private final CopyOnWriteArrayList<SurfaceHolder.Callback> callbacks = new CopyOnWriteArrayList<>();
    private Surface surface;

    private final SurfaceHolder holder = new SurfaceHolder() {
        @Override
        public void addCallback(Callback callback) {
            callbacks.addIfAbsent(callback);
        }

        @Override
        public void removeCallback(Callback callback) {
            callbacks.remove(callback);
        }

        @Override
        public Surface getSurface() {
            return surface;
        }

        @Override
        public Rect getSurfaceFrame() {
            return new Rect(0, 0, getWidth(), getHeight());
        }

        @Override
        public void setSizeFromLayout() {}
    };

    public SurfaceView(Context context) {
        super(context);
    }

    public final SurfaceHolder getHolder() {
        return holder;
    }

    /** A vista entrou no ecrã (com a superfície dela) ou saiu dele (null). */
    protected final void setSurface(Surface next) {
        if (surface != null) {
            for (SurfaceHolder.Callback callback : callbacks) callback.surfaceDestroyed(holder);
            surface.release();
        }
        surface = next;
        if (next != null) for (SurfaceHolder.Callback callback : callbacks) callback.surfaceCreated(holder);
    }
}
