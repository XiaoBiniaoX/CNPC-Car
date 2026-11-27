package bin.cnpccar.core;

import bin.cnpccar.CNPCCar;
import java.util.concurrent.*;

/** Main-thread owned. Worker inputs must contain no entity, world, NBT or callback. */
public final class PureTasks {
    private static ThreadPoolExecutor executor;
    private PureTasks() {}
    public static void start() {
        stop();
        executor=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(32),work->{ Thread t=new Thread(work,"cnpccar-pure"); t.setDaemon(true); return t; },new ThreadPoolExecutor.AbortPolicy());
    }
    public static <T> Future<T> submit(Callable<T> calculation) {
        if(executor==null) return null; FutureTask<T> task=new FutureTask<>(calculation);
        try { executor.execute(task); return task; } catch(RejectedExecutionException full) { return null; }
    }
    public static void cancel(Future<?> task) { if(task==null)return; task.cancel(true); if(executor!=null)executor.remove((Runnable)task); }
    /** Never block the tick, even when a caller has not yet checked isDone. */
    public static <T> T result(Future<T> task,T fallback,String operation) {
        if(task==null||!task.isDone())return fallback;
        try { return task.get(); }
        catch(CancellationException canceled) { return fallback; }
        catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); return fallback; }
        catch(ExecutionException failed) { CNPCCar.LOGGER.warn("Car pure {} calculation failed",operation,failed.getCause()); return fallback; }
    }
    public static void stop() { if(executor==null)return; for(Runnable task:executor.shutdownNow())((Future<?>)task).cancel(true); executor=null; }
}
