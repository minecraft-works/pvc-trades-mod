package com.minecraftworks.pvctrades.mapart;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;

import org.jspecify.annotations.Nullable;

/**
 * Fetches the website's map art index from the history Worker ({@code GET /map-art}), asking with the last
 * entity tag so an unchanged index costs a 304. Not thread-safe: call {@link #fetch} again only after the
 * previous fetch completed.
 */
public final class MapArtIndexFetcher {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    // HTTP/1.1, as the sync client: Java's h2c upgrade on plain http stalls Node servers
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TIMEOUT)
            .build();
    private final URI uri;
    private final String userAgent;
    private @Nullable String etag;

    /** @param historyUrl the history Worker, e.g. {@code https://pvc-history.minecraft-works.workers.dev/} */
    public MapArtIndexFetcher(URI historyUrl, String userAgent) {
        String base = historyUrl.toString();
        this.uri = URI.create(base.endsWith("/") ? base + "map-art" : base + "/map-art");
        this.userAgent = userAgent;
    }

    /** The newer index, or empty when it did not change since the last fetch. */
    public CompletableFuture<Optional<MapArtIndex>> fetch() {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .header("Accept-Encoding", "gzip");
        String known = etag;
        if (known != null) {
            request.header("If-None-Match", known);
        }
        return http.sendAsync(request.build(), HttpResponse.BodyHandlers.ofInputStream())
                .thenApply(this::read);
    }

    private Optional<MapArtIndex> read(HttpResponse<InputStream> response) {
        try (InputStream body = response.body()) {
            if (response.statusCode() == 304) {
                return Optional.empty();
            }
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Map art index: HTTP " + response.statusCode());
            }
            boolean gzip = response.headers()
                    .firstValue("Content-Encoding")
                    .map(encoding -> encoding.equalsIgnoreCase("gzip"))
                    .orElse(false);
            String json;
            try (InputStream decoded = gzip ? new GZIPInputStream(body) : body) {
                json = new String(decoded.readAllBytes(), StandardCharsets.UTF_8);
            }
            MapArtIndex index = MapArtIndex.parse(json);
            etag = response.headers().firstValue("ETag").orElse(null);
            return Optional.of(index);
        } catch (IOException e) {
            throw new IllegalStateException("Map art index could not be read", e);
        }
    }
}
