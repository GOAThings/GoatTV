package android.view;

/** Onde o vídeo se desenha: um lugar no palco (ver VideoView). Um sem palco é para abrir só o som. */
public class Surface {
    private final Object place;
    private volatile boolean valid = true;

    public Surface(Object place) {
        this.place = place;
    }

    public final Object getPlace() {
        return place;
    }

    public boolean isValid() {
        return valid;
    }

    public void release() {
        valid = false;
    }
}
