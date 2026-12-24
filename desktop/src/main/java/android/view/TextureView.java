package android.view;

import android.content.Context;
import android.graphics.SurfaceTexture;

/** No Android, a vista das imagens pequenas da TV; aqui todas usam a {@link SurfaceView}. */
public class TextureView extends View {
    public interface SurfaceTextureListener {
        void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height);

        void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height);

        boolean onSurfaceTextureDestroyed(SurfaceTexture texture);

        void onSurfaceTextureUpdated(SurfaceTexture texture);
    }

    private SurfaceTextureListener listener;

    public TextureView(Context context) {
        super(context);
    }

    public SurfaceTextureListener getSurfaceTextureListener() {
        return listener;
    }

    public void setSurfaceTextureListener(SurfaceTextureListener listener) {
        this.listener = listener;
    }

    public SurfaceTexture getSurfaceTexture() {
        return null;
    }
}
