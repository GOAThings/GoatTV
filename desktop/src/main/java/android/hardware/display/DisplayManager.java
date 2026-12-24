package android.hardware.display;

import android.view.Display;

/** Os ecrãs do computador; não há nenhum registado (ver HdrType.supportedByDisplay): o HDR converte-se sempre. */
public abstract class DisplayManager {
    public abstract Display getDisplay(int id);
}
