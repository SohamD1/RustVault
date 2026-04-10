package com.rustvault.api.cli;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Scanner;

public final class InteractiveCli {
    private InteractiveCli() {}

    public static void main(String[] args) throws Exception {
        String baseUrl = args.length > 0 ? args[0] : "http://localhost:8080";
        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

        System.out.println("RustVault CLI");
        System.out.println("Commands: put <key> <value>, get <key>, delete <key>, scan <prefix>, quit");

        try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
            while (true) {
                System.out.print("> ");
                if (!scanner.hasNextLine()) {
                    break;
                }

                String line = scanner.nextLine().trim();
                if (line.isEmpty()) {
                    continue;
                }
                if (line.equalsIgnoreCase("quit") || line.equalsIgnoreCase("exit")) {
                    break;
                }

                try {
                    String[] parts = line.split("\\s+", 3);
                    switch (parts[0].toLowerCase()) {
                        case "put" -> put(client, baseUrl, parts);
                        case "get" -> get(client, baseUrl, parts);
                        case "delete" -> delete(client, baseUrl, parts);
                        case "scan" -> scan(client, baseUrl, parts);
                        default -> System.out.println("Unknown command");
                    }
                } catch (Exception exception) {
                    System.out.println("Request failed: " + exception.getMessage());
                }
            }
        }
    }

    private static void put(HttpClient client, String baseUrl, String[] parts) throws IOException, InterruptedException {
        if (parts.length < 3) {
            System.out.println("Usage: put <key> <value>");
            return;
        }

        String body = "{\"value\":\"" + escape(parts[2]) + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/kv/" + parts[1]))
            .timeout(Duration.ofSeconds(2))
            .header("Content-Type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(body))
            .build();
        print(client.send(request, HttpResponse.BodyHandlers.ofString()));
    }

    private static void get(HttpClient client, String baseUrl, String[] parts) throws IOException, InterruptedException {
        if (parts.length < 2) {
            System.out.println("Usage: get <key>");
            return;
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/kv/" + parts[1]))
            .timeout(Duration.ofSeconds(2))
            .GET()
            .build();
        print(client.send(request, HttpResponse.BodyHandlers.ofString()));
    }

    private static void delete(HttpClient client, String baseUrl, String[] parts) throws IOException, InterruptedException {
        if (parts.length < 2) {
            System.out.println("Usage: delete <key>");
            return;
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/kv/" + parts[1]))
            .timeout(Duration.ofSeconds(2))
            .DELETE()
            .build();
        print(client.send(request, HttpResponse.BodyHandlers.ofString()));
    }

    private static void scan(HttpClient client, String baseUrl, String[] parts) throws IOException, InterruptedException {
        if (parts.length < 2) {
            System.out.println("Usage: scan <prefix>");
            return;
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/kv?prefix=" + parts[1]))
            .timeout(Duration.ofSeconds(2))
            .GET()
            .build();
        print(client.send(request, HttpResponse.BodyHandlers.ofString()));
    }

    private static void print(HttpResponse<String> response) {
        System.out.printf("%d %s%n", response.statusCode(), response.body());
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

