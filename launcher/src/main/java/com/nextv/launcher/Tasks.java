package com.nextv.launcher;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 全项目共用的后台执行器。之前 12 处各自 {@code new Thread(...)}：没有上限、名字散乱、排查时分不清。
 * <p>
 * 不走这里的三个池是有意的：{@code PlayHistory} 要串行（单线程），{@code PosterLoader} 要后进先出，
 * 内核的 {@code SPIDER_POOL} 要和普通 IO 隔离（spider 调用可能卡住）。
 * <p>
 * 队列满时在调用线程同步执行（CallerRunsPolicy），不丢任务；当前负载远到不了 64。
 */
final class Tasks {
    private static final int CORE = 4;
    private static final int MAX = 8;
    private static final int QUEUE = 64;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(
            CORE, MAX, 30L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(QUEUE),
            new ThreadFactory() {
                private final AtomicInteger count = new AtomicInteger();

                @Override
                public Thread newThread(Runnable runnable) {
                    Thread thread = new Thread(runnable, "nextv-io-" + count.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                }
            },
            new ThreadPoolExecutor.CallerRunsPolicy());

    static {
        IO.allowCoreThreadTimeOut(true);
    }

    /** 测试注入：替换后台池与主线程投递（JVM 单测没有 Looper，用同步执行器让流程原地跑完）。传 null 恢复默认。 */
    private static volatile Executor ioOverride;
    private static volatile Executor mainOverride;

    static void install(Executor io, Executor main) {
        ioOverride = io;
        mainOverride = main;
    }

    private Tasks() {
    }

    /** 在后台执行。label 只用于日志，方便知道是哪条流程。 */
    static void io(final String label, final Runnable task) {
        if (task == null) {
            return;
        }
        Executor executor = ioOverride != null ? ioOverride : IO;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                String previous = Thread.currentThread().getName();
                Thread.currentThread().setName(previous + ":" + label);
                try {
                    task.run();
                } catch (Throwable error) {
                    Notice.warn(Notice.SHELL, "task " + label + " threw", error);
                } finally {
                    Thread.currentThread().setName(previous);
                }
            }
        });
    }

    static void io(Runnable task) {
        io("io", task);
    }

    /** 投递到主线程。 */
    static void main(Runnable task) {
        if (task == null) {
            return;
        }
        Executor executor = mainOverride;
        if (executor != null) {
            executor.execute(task);
        } else {
            MAIN.post(task);
        }
    }

    /** 当前活跃的后台线程数，调试用。 */
    static int active() {
        return IO.getActiveCount();
    }
}
