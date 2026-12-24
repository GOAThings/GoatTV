package android.os;

/** Corre trabalho na thread do {@link Looper}, já ou daqui a um bocado, pela ordem em que foi pedido. */
public class Handler {
    public interface Callback {
        boolean handleMessage(Message message);
    }

    private final Looper looper;
    private final Callback callback;

    public Handler(Looper looper) {
        this(looper, null);
    }

    public Handler(Looper looper, Callback callback) {
        this.looper = looper;
        this.callback = callback;
    }

    public final Looper getLooper() {
        return looper;
    }

    public void handleMessage(Message message) {}

    public void dispatchMessage(Message message) {
        if (message.callback != null) {
            message.callback.run();
            return;
        }
        if (callback == null || !callback.handleMessage(message)) handleMessage(message);
    }

    public final boolean post(Runnable task) {
        return postDelayed(task, 0);
    }

    public final boolean postDelayed(Runnable task, long delayMs) {
        return sendMessageAtTime(Message.obtain(this, task), SystemClock.uptimeMillis() + Math.max(0, delayMs));
    }

    public final boolean postAtTime(Runnable task, long uptimeMs) {
        return sendMessageAtTime(Message.obtain(this, task), uptimeMs);
    }

    public final boolean postAtFrontOfQueue(Runnable task) {
        return sendMessageAtTime(Message.obtain(this, task), 0);
    }

    public final void removeCallbacks(Runnable task) {
        looper.remove(message -> message.target == this && message.callback == task);
    }

    public final void removeMessages(int what) {
        looper.remove(message -> message.target == this && message.callback == null && message.what == what);
    }

    public final void removeCallbacksAndMessages(Object token) {
        looper.remove(message -> message.target == this && (token == null || message.obj == token));
    }

    public final boolean hasMessages(int what) {
        return looper.has(message -> message.target == this && message.callback == null && message.what == what);
    }

    public final Message obtainMessage() {
        return Message.obtain(this);
    }

    public final Message obtainMessage(int what) {
        return obtainMessage(what, 0, 0, null);
    }

    public final Message obtainMessage(int what, Object obj) {
        return obtainMessage(what, 0, 0, obj);
    }

    public final Message obtainMessage(int what, int arg1, int arg2) {
        return obtainMessage(what, arg1, arg2, null);
    }

    public final Message obtainMessage(int what, int arg1, int arg2, Object obj) {
        Message message = Message.obtain(this);
        message.what = what;
        message.arg1 = arg1;
        message.arg2 = arg2;
        message.obj = obj;
        return message;
    }

    public final boolean sendEmptyMessage(int what) {
        return sendMessage(obtainMessage(what));
    }

    public final boolean sendEmptyMessageDelayed(int what, long delayMs) {
        return sendMessageDelayed(obtainMessage(what), delayMs);
    }

    public final boolean sendEmptyMessageAtTime(int what, long uptimeMs) {
        return sendMessageAtTime(obtainMessage(what), uptimeMs);
    }

    public final boolean sendMessage(Message message) {
        return sendMessageDelayed(message, 0);
    }

    public final boolean sendMessageDelayed(Message message, long delayMs) {
        return sendMessageAtTime(message, SystemClock.uptimeMillis() + Math.max(0, delayMs));
    }

    public final boolean sendMessageAtFrontOfQueue(Message message) {
        return sendMessageAtTime(message, 0);
    }

    public boolean sendMessageAtTime(Message message, long uptimeMs) {
        message.target = this;
        message.when = uptimeMs;
        looper.enqueue(message);
        return true;
    }
}
