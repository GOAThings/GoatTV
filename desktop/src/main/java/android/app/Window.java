package android.app;

/** A janela, para o que a app do Android lhe pede: encher o ecrã. */
public interface Window {
    boolean getFullscreen();

    void setFullscreen(boolean fullscreen);
}
