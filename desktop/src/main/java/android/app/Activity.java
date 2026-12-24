package android.app;

import android.content.Context;
import android.content.res.Configuration;
import android.view.View;

/** A janela da app, com o que os ecrãs pedem dela (ver MainActivity). */
public abstract class Activity extends Context {
    private final Application application;

    /** Só para as rotações do telemóvel. */
    public int requestedOrientation = -1;

    protected Activity(Application application, Configuration configuration) {
        super(application.getFolder(), configuration);
        this.application = application;
    }

    public final Application getApplication() {
        return application;
    }

    @Override
    public Context getApplicationContext() {
        return application;
    }

    public abstract Window getWindow();

    /** O que tem o teclado (ver View.onCheckIsTextEditor), ou null. */
    public abstract View getCurrentFocus();

    public abstract boolean isInPictureInPictureMode();

    public abstract void finish();
}
