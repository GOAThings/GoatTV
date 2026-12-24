package android.view;

/**
 * As teclas, pelos nomes do Android e com os números das do Windows (os do AWT, os mesmos de Key.nativeKeyCode no Compose):
 * o que a app do Android compara dá certo aqui. As que o teclado não tem ficam com números que nenhuma tecla usa.
 */
public final class KeyEvent {
    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;

    /** Voltar: num computador é o Esc. */
    public static final int KEYCODE_BACK = java.awt.event.KeyEvent.VK_ESCAPE;
    public static final int KEYCODE_ESCAPE = java.awt.event.KeyEvent.VK_ESCAPE;
    public static final int KEYCODE_ENTER = java.awt.event.KeyEvent.VK_ENTER;
    public static final int KEYCODE_SPACE = java.awt.event.KeyEvent.VK_SPACE;
    public static final int KEYCODE_TAB = java.awt.event.KeyEvent.VK_TAB;
    public static final int KEYCODE_DEL = java.awt.event.KeyEvent.VK_BACK_SPACE;
    public static final int KEYCODE_PAGE_UP = java.awt.event.KeyEvent.VK_PAGE_UP;
    public static final int KEYCODE_PAGE_DOWN = java.awt.event.KeyEvent.VK_PAGE_DOWN;
    public static final int KEYCODE_DPAD_LEFT = java.awt.event.KeyEvent.VK_LEFT;
    public static final int KEYCODE_DPAD_UP = java.awt.event.KeyEvent.VK_UP;
    public static final int KEYCODE_DPAD_RIGHT = java.awt.event.KeyEvent.VK_RIGHT;
    public static final int KEYCODE_DPAD_DOWN = java.awt.event.KeyEvent.VK_DOWN;
    public static final int KEYCODE_0 = java.awt.event.KeyEvent.VK_0;
    public static final int KEYCODE_9 = java.awt.event.KeyEvent.VK_9;
    public static final int KEYCODE_F = java.awt.event.KeyEvent.VK_F;
    public static final int KEYCODE_M = java.awt.event.KeyEvent.VK_M;
    public static final int KEYCODE_NUMPAD_0 = java.awt.event.KeyEvent.VK_NUMPAD0;
    public static final int KEYCODE_NUMPAD_9 = java.awt.event.KeyEvent.VK_NUMPAD9;
    public static final int KEYCODE_MENU = java.awt.event.KeyEvent.VK_CONTEXT_MENU;

    public static final int KEYCODE_DPAD_CENTER = -1;
    public static final int KEYCODE_NUMPAD_ENTER = -2;
    public static final int KEYCODE_SEARCH = -3;
    public static final int KEYCODE_VOICE_ASSIST = -4;
    public static final int KEYCODE_PROG_RED = -5;
    public static final int KEYCODE_PROG_GREEN = -6;
    public static final int KEYCODE_PROG_YELLOW = -7;
    public static final int KEYCODE_PROG_BLUE = -8;
    public static final int KEYCODE_CHANNEL_UP = -9;
    public static final int KEYCODE_CHANNEL_DOWN = -10;
    public static final int KEYCODE_MEDIA_PLAY_PAUSE = -11;
    public static final int KEYCODE_INFO = -12;
    public static final int KEYCODE_GUIDE = -13;

    private final int action;
    private final int keyCode;
    private final int repeatCount;
    private final boolean ctrl;
    private final boolean shift;
    private final boolean alt;

    public KeyEvent(int action, int keyCode, int repeatCount, boolean ctrl, boolean shift, boolean alt) {
        this.action = action;
        this.keyCode = keyCode;
        this.repeatCount = repeatCount;
        this.ctrl = ctrl;
        this.shift = shift;
        this.alt = alt;
    }

    public int getAction() {
        return action;
    }

    public int getKeyCode() {
        return keyCode;
    }

    public int getRepeatCount() {
        return repeatCount;
    }

    public boolean isCtrlPressed() {
        return ctrl;
    }

    public boolean isShiftPressed() {
        return shift;
    }

    public boolean isAltPressed() {
        return alt;
    }

    public boolean hasNoModifiers() {
        return !ctrl && !shift && !alt;
    }

    public boolean isMetaPressed() {
        return false;
    }
}
