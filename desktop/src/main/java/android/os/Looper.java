package android.os;

import java.awt.EventQueue;
import java.util.PriorityQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** A fila de mensagens de uma thread. No Windows só há a principal, que é a da interface (a do AWT, a mesma do Compose). */
public final class Looper {
    private static final Looper MAIN = new Looper();
    private static final ScheduledThreadPoolExecutor TIMER = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "main-timer");
        thread.setDaemon(true);
        return thread;
    });

    private final PriorityQueue<Message> queue = new PriorityQueue<>((a, b) -> a.when != b.when ? Long.compare(a.when, b.when) : Long.compare(a.order, b.order));
    private long order;

    private Looper() {}

    public static Looper getMainLooper() {
        return MAIN;
    }

    public static Looper myLooper() {
        return EventQueue.isDispatchThread() ? MAIN : null;
    }

    public Thread getThread() {
        return EventQueue.isDispatchThread() ? Thread.currentThread() : null;
    }

    public boolean isCurrentThread() {
        return EventQueue.isDispatchThread();
    }

    /** Cada mensagem marca uma ida à fila, à hora dela; se entretanto a tiraram, essa ida não encontra nada. */
    void enqueue(Message message) {
        synchronized (queue) {
            message.order = message.when == 0 ? -(++order) : ++order;
            queue.add(message);
        }
        long wait = message.when - SystemClock.uptimeMillis();
        if (wait <= 0) {
            EventQueue.invokeLater(this::dispatch);
        } else {
            TIMER.schedule(() -> EventQueue.invokeLater(this::dispatch), wait, TimeUnit.MILLISECONDS);
        }
    }

    void remove(java.util.function.Predicate<Message> which) {
        synchronized (queue) {
            queue.removeIf(which);
        }
    }

    boolean has(java.util.function.Predicate<Message> which) {
        synchronized (queue) {
            return queue.stream().anyMatch(which);
        }
    }

    private void dispatch() {
        Message message;
        synchronized (queue) {
            message = queue.peek();
            if (message == null || message.when > SystemClock.uptimeMillis()) return;
            queue.poll();
        }
        message.target.dispatchMessage(message);
    }
}
