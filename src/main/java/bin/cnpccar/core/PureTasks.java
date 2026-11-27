package bin.cnpccar.core;

import bin.cnpccar.CNPCCar;
import java.util.concurrent.*;

/** Main-thread-owned scheduler. Workers receive only immutable values, never entities/worlds/callbacks. */
public final class PureTasks {
    private static ThreadPoolExecutor executor;
    private PureTasks() {}
    public static void start() {
        executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(32), work -> {
            Thread thread = new Thread(work, "cnpccar-pure"); thread.setDaemon(true); return thread;
        }, new ThreadPoolExecutor.AbortPolicy());
    }
    /** A full queue defers work; never run expensive computation on the submitting server thread. */
    public static <T> Future<T> submit(Callable<T> calculation) {
        if (executor == null) return null;
        FutureTask<T> task = new FutureTask<>(calculation);
        try { executor.execute(task); return task; }
        catch (RejectedExecutionException full) { return null; }
    }
    public static void cancel(Future<?> task) {
        if (task == null) return;
        task.cancel(true);
        if (executor != null) executor.remove((Runnable)task);
    }
    /** Call only after isDone(), from the server tick. Never waits for pending work. */
    public static <T> T result(Future<T> task, T fallback, String operation) {
        try { return task.get(); }
        catch (CancellationException canceled) { return fallback; }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return fallback; }
        catch (ExecutionException failed) { CNPCCar.LOGGER.warn("Car pure {} calculation failed", operation, failed.getCause()); return fallback; }
    }
    public static void stop() {
        if (executor == null) return;
        for (Runnable pending : executor.shutdownNow()) ((Future<?>)pending).cancel(true);
        executor = null;
    }
}
