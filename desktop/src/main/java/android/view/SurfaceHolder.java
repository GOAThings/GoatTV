package android.view;

import android.graphics.Rect;

/** Quem tem a {@link Surface} e diz quando ela aparece e desaparece. */
public interface SurfaceHolder {
    interface Callback {
        void surfaceCreated(SurfaceHolder holder);

        void surfaceChanged(SurfaceHolder holder, int format, int width, int height);

        void surfaceDestroyed(SurfaceHolder holder);
    }

    void addCallback(Callback callback);

    void removeCallback(Callback callback);

    Surface getSurface();

    Rect getSurfaceFrame();

    void setSizeFromLayout();
}
