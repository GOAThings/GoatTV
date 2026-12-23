package android.os;

/** Uma mensagem à espera da hora dela na fila do {@link Looper}. */
public final class Message {
    public int what;
    public int arg1;
    public int arg2;
    public Object obj;

    Handler target;
    Runnable callback;
    long when;
    long order;

    public static Message obtain() {
        return new Message();
    }

    public static Message obtain(Handler handler) {
        Message message = new Message();
        message.target = handler;
        return message;
    }

    public static Message obtain(Handler handler, Runnable callback) {
        Message message = obtain(handler);
        message.callback = callback;
        return message;
    }

    public Handler getTarget() {
        return target;
    }

    public Runnable getCallback() {
        return callback;
    }

    public void setTarget(Handler target) {
        this.target = target;
    }

    public void sendToTarget() {
        target.sendMessage(this);
    }

    public void setAsynchronous(boolean async) {}

    public void recycle() {}
}
