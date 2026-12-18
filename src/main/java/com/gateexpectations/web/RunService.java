package com.gateexpectations.web;

import com.gateexpectations.scenario.GeneratedScenario;
import com.gateexpectations.scenario.ScenarioGenerator;
import com.gateexpectations.sim.RunResult;
import com.gateexpectations.sim.Simulator;
import com.gateexpectations.strategy.DpStrategy;
import com.gateexpectations.strategy.GreedyStrategy;
import com.gateexpectations.strategy.StaticStrategy;
import com.gateexpectations.strategy.Strategy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** On-demand runs through 2 solver threads, 30 s timeout, LRU cache of 60 and bounded admission. */
public final class RunService {
    public static final int SOLVER_THREADS = 2;
    public static final int TIMEOUT_SECONDS = 30;
    public static final int CACHE_ENTRIES = 60;
    public static final int MAX_OUTSTANDING_TASKS = 12;

    public record CompareRuns(RunResult staticRun, RunResult greedyRun, RunResult dpRun) {
    }

    private final Object lock = new Object();
    private final LinkedHashMap<String, RunResult> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, RunResult> eldest) {
            return size() > CACHE_ENTRIES;
        }
    };
    private final Map<String, CompletableFuture<RunResult>> inFlight = new HashMap<>();
    private final Semaphore capacity = new Semaphore(MAX_OUTSTANDING_TASKS);
    private final AtomicInteger threadCounter = new AtomicInteger();
    private final ExecutorService pool = new ThreadPoolExecutor(
            SOLVER_THREADS, SOLVER_THREADS, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(),
            r -> {
                Thread thread = new Thread(r, "solver-" + threadCounter.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });

    public static String key(String presetId, int seed, String strategyId) {
        return presetId + ":" + seed + ":" + strategyId;
    }

    public RunResult run(String presetId, int seed, String strategyId) {
        List<CompletableFuture<RunResult>> futures = request(presetId, seed, List.of(strategyId));
        return await(futures).get(0);
    }

    public CompareRuns compare(String presetId, int seed) {
        List<String> strategies = List.of(StaticStrategy.ID, GreedyStrategy.ID, DpStrategy.ID);
        List<RunResult> results = await(request(presetId, seed, strategies));
        return new CompareRuns(results.get(0), results.get(1), results.get(2));
    }

    public int cacheSize() {
        synchronized (lock) {
            return cache.size();
        }
    }

    private List<CompletableFuture<RunResult>> request(String presetId, int seed, List<String> strategies) {
        List<CompletableFuture<RunResult>> slots = new ArrayList<>();
        List<Pending> pending = new ArrayList<>();
        synchronized (lock) {
            List<String> keys = new ArrayList<>();
            int newCount = 0;
            for (String strategyId : strategies) {
                String k = key(presetId, seed, strategyId);
                keys.add(k);
                RunResult cached = cache.get(k);
                if (cached != null) {
                    slots.add(CompletableFuture.completedFuture(cached));
                    continue;
                }
                CompletableFuture<RunResult> running = inFlight.get(k);
                if (running != null) {
                    slots.add(running);
                    continue;
                }
                slots.add(null);
                newCount++;
            }
            if (newCount > 0 && !capacity.tryAcquire(newCount)) {
                throw new ApiException(429, "BUSY", "Solver pool is busy; retry later");
            }
            int slotIndex = 0;
            for (String strategyId : strategies) {
                String k = keys.get(slotIndex);
                CompletableFuture<RunResult> slot = slots.get(slotIndex);
                slotIndex++;
                if (slot != null) {
                    continue;
                }
                CompletableFuture<RunResult> future = new CompletableFuture<>();
                slots.set(slotIndex - 1, future);
                inFlight.put(k, future);
                pending.add(new Pending(k, presetId, seed, strategyId, future));
            }
            for (Pending task : pending) {
                try {
                    pool.execute(() -> execute(task));
                } catch (RuntimeException e) {
                    inFlight.remove(task.key, task.future);
                    task.future.completeExceptionally(e);
                    capacity.release();
                    throw new ApiException(429, "BUSY", "Solver pool is busy; retry later");
                }
            }
        }
        return slots;
    }

    private void execute(Pending task) {
        try {
            RunResult result = compute(task.presetId, task.seed, task.strategyId);
            synchronized (lock) {
                cache.put(task.key, result);
            }
            task.future.complete(result);
        } catch (Throwable error) {
            task.future.completeExceptionally(error);
        } finally {
            synchronized (lock) {
                inFlight.remove(task.key, task.future);
            }
            capacity.release();
        }
    }

    private static RunResult compute(String presetId, int seed, String strategyId) {
        GeneratedScenario generated = ScenarioGenerator.generate(presetId, seed);
        Strategy strategy = switch (strategyId) {
            case StaticStrategy.ID -> new StaticStrategy();
            case GreedyStrategy.ID -> new GreedyStrategy();
            case DpStrategy.ID -> new DpStrategy();
            default -> throw new IllegalArgumentException("unknown strategy: " + strategyId);
        };
        return Simulator.run(generated, strategy);
    }

    private static List<RunResult> await(List<CompletableFuture<RunResult>> futures) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        List<RunResult> results = new ArrayList<>();
        for (CompletableFuture<RunResult> future : futures) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0L) {
                throw timeout();
            }
            try {
                results.add(future.get(remaining, TimeUnit.NANOSECONDS));
            } catch (TimeoutException e) {
                throw timeout();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("request interrupted while waiting for a run");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (cause instanceof Error error) {
                    throw error;
                }
                throw new IllegalStateException("run failed");
            }
        }
        return results;
    }

    private static ApiException timeout() {
        return new ApiException(503, "RUN_TIMEOUT", "Run took longer than " + TIMEOUT_SECONDS + " seconds");
    }

    private record Pending(String key, String presetId, int seed, String strategyId,
                           CompletableFuture<RunResult> future) {
    }
}
