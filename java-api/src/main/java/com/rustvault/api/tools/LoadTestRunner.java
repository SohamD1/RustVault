package com.rustvault.api.tools;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class LoadTestRunner {
    private LoadTestRunner() {}

    public static void main(String[] args) throws Exception {
        String baseUrl = args.length > 0 ? args[0] : "http://localhost:8080";
        int totalRequests = args.length > 1 ? Integer.parseInt(args[1]) : 10_000;
        int concurrency = args.length > 2 ? Integer.parseInt(args[2]) : 64;

        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

        System.out.printf("Running %,d PUTs and %,d GETs with concurrency %d%n", totalRequests, totalRequests, concurrency);

        PhaseResult putResult = executePhase(client, baseUrl, totalRequests, concurrency, true);
        PhaseResult getResult = executePhase(client, baseUrl, totalRequests, concurrency, false);

        printSummary("PUT", putResult);
        printSummary("GET", getResult);
    }

    private static PhaseResult executePhase(
        HttpClient client,
        String baseUrl,
        int totalRequests,
        int concurrency,
        boolean writePhase
    ) throws InterruptedException, ExecutionException {
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        List<Future<Long>> futures = new ArrayList<>();
        long startedAt = System.nanoTime();

        for (int i = 0; i < totalRequests; i++) {
            final int index = i;
            futures.add(executor.submit(task(client, baseUrl, index, writePhase)));
        }

        List<Long> latencies = new ArrayList<>(totalRequests);
        for (Future<Long> future : futures) {
            latencies.add(future.get());
        }

        executor.shutdown();
        return new PhaseResult(latencies, System.nanoTime() - startedAt);
    }

    private static Callable<Long> task(HttpClient client, String baseUrl, int index, boolean writePhase) {
        return () -> {
            String key = "load:" + index;
            long startedAt = System.nanoTime();
            if (writePhase) {
                String body = "{\"value\":\"value-" + index + "\"}";
                send(client, HttpRequest.newBuilder(URI.create(baseUrl + "/kv/" + key))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(body))
                    .build());
            } else {
                send(client, HttpRequest.newBuilder(URI.create(baseUrl + "/kv/" + key))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build());
            }
            return System.nanoTime() - startedAt;
        };
    }

    private static void send(HttpClient client, HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 400) {
            throw new IOException("unexpected status " + response.statusCode() + ": " + response.body());
        }
    }

    private static void printSummary(String label, PhaseResult result) {
        List<Long> sorted = new ArrayList<>(result.latenciesNanos());
        Collections.sort(sorted);

        double throughput = result.elapsedNanos() == 0
            ? 0
            : (sorted.size() * 1_000_000_000d) / result.elapsedNanos();

        System.out.printf(
            "%s throughput=%.2f ops/sec p50=%.2f ms p99=%.2f ms%n",
            label,
            throughput,
            nanosToMillis(percentile(sorted, 0.50)),
            nanosToMillis(percentile(sorted, 0.99))
        );
    }

    private static long percentile(List<Long> sortedValues, double percentile) {
        if (sortedValues.isEmpty()) {
            return 0;
        }
        int index = (int) Math.min(sortedValues.size() - 1, Math.ceil(percentile * sortedValues.size()) - 1);
        return sortedValues.get(index);
    }

    private static double nanosToMillis(long nanos) {
        return nanos / 1_000_000d;
    }

    private record PhaseResult(List<Long> latenciesNanos, long elapsedNanos) {}
}
