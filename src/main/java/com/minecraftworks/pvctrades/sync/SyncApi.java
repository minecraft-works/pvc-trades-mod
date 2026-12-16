package com.minecraftworks.pvctrades.sync;

import java.io.IOException;
import java.io.Serial;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

/** The sync Worker's HTTP requests the mod needs. Sends no {@code Origin} header. */
public final class SyncApi {
    /** A paired device's credentials. */
    public record Credentials(String token, String deviceId) {}

    /** A refused request: the HTTP status and the Worker's error code, when it sent one. */
    public static final class SyncApiException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        private final int status;
        private final @Nullable String code;
        // Not kept when serialised: it only matters to the request that got it
        private final transient List<String> missing;

        public SyncApiException(int status, @Nullable String code, List<String> missing) {
            super("HTTP " + status + (code == null ? "" : " " + code));
            this.status = status;
            this.code = code;
            this.missing = List.copyOf(missing);
        }

        /** The pictures a larger picture needs first ({@code 409 missing-pictures}); empty otherwise. */
        public List<String> missing() {
            return missing;
        }

        public int status() {
            return status;
        }

        public @Nullable String code() {
            return code;
        }
    }

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    // HTTP/1.1: on plain http, HTTP/2's "Upgrade: h2c" stalls Node servers (the local dev server)
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TIMEOUT)
            .build();
    private final URI base;
    private final String userAgent;

    public SyncApi(URI base, String userAgent) {
        this.base = directory(base);
        this.userAgent = userAgent;
    }

    /** The sync URL as a directory, so paths resolve below it. */
    static URI directory(URI base) {
        String text = base.toString();
        return text.endsWith("/") ? base : URI.create(text + "/");
    }

    /** Joins the account of a pairing code ({@code POST /pairing/claim}). */
    public CompletableFuture<Credentials> claim(String code, String deviceName) {
        HttpRequest request = request("pairing/claim")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        claimBody(code, deviceName).toString()))
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            if (response.statusCode() != 201) {
                throw new CompletionException(refusal(response));
            }
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            return new Credentials(
                    json.get("token").getAsString(), json.get("deviceId").getAsString());
        });
    }

    /** The body of {@code POST /pairing/claim}: {@code { code, name, kind: "mod" }}. */
    static JsonObject claimBody(String code, String deviceName) {
        JsonObject body = new JsonObject();
        body.addProperty("code", code);
        body.addProperty("name", deviceName);
        body.addProperty("kind", "mod");
        return body;
    }

    /** Removes a device from the account ({@code DELETE /devices/<id>}); its token stops working. */
    public CompletableFuture<Void> removeDevice(String token, String deviceId) {
        HttpRequest request = request("devices/" + deviceId)
                .header("Authorization", "Bearer " + token)
                .DELETE()
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            if (response.statusCode() != 204) {
                throw new CompletionException(refusal(response));
            }
            return null;
        });
    }

    /**
     * Reports a server shop seen in the game ({@code POST /shops}, game mods only).
     *
     * @return true when it is published (the website lists it within a few minutes), false when it waits for review
     *     because the account is not trusted yet (202)
     */
    public CompletableFuture<Boolean> reportShop(String token, JsonObject shop) {
        return publish("shops", token, shop);
    }

    /**
     * Adds a map art picture to a listed shop's item ({@code POST /map-art}, game mods only).
     *
     * @return true when it is published, false when it waits for review because the account is not trusted yet (202)
     */
    public CompletableFuture<Boolean> reportMapArt(String token, JsonObject picture) {
        return publish("map-art", token, picture);
    }

    /**
     * Adds a larger picture, after its maps ({@code POST /map-art/piece}, game mods only). A {@link SyncApiException}
     * of 409 lists the pictures to send first ({@link SyncApiException#missing()}).
     *
     * @return true when it is published, false when it waits for review (202)
     */
    public CompletableFuture<Boolean> reportMapArtPiece(String token, JsonObject piece) {
        return publish("map-art/piece", token, piece);
    }

    /**
     * Reports item frames where sent pictures and larger pictures hang ({@code POST /map-art/seen}, game mods only).
     *
     * @return true when published, false when they wait for review (202)
     */
    public CompletableFuture<Boolean> reportMapArtSeen(String token, JsonObject places) {
        return publish("map-art/seen", token, places);
    }

    /**
     * Tells the bundles of map art a listed shop sells ({@code POST /map-art/bundles}, game mods only).
     *
     * @return true when published, false when they wait for review (202)
     */
    public CompletableFuture<Boolean> reportMapArtBundles(String token, JsonObject bundles) {
        return publish("map-art/bundles", token, bundles);
    }

    /**
     * Tells the server's items the player saw ({@code POST /collectables}, game mods only).
     *
     * @return true when published, false when they wait for review (202)
     */
    public CompletableFuture<Boolean> reportCollectables(String token, JsonObject items) {
        return publish("collectables", token, items);
    }

    /** A report that is published (204) or waits for review (202). */
    private CompletableFuture<Boolean> publish(String path, String token, JsonObject body) {
        HttpRequest request = request(path)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
            return switch (response.statusCode()) {
                case 204 -> true;
                case 202 -> false;
                default -> throw new CompletionException(refusal(response));
            };
        });
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(base.resolve(path)).timeout(TIMEOUT).header("User-Agent", userAgent);
    }

    private static SyncApiException refusal(HttpResponse<String> response) {
        @Nullable String code = null;
        List<String> missing = new ArrayList<>();
        try {
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            if (json.has("error")) {
                code = json.get("error").getAsString();
            }
            if (json.has("missing")) {
                for (JsonElement hash : json.getAsJsonArray("missing")) {
                    missing.add(hash.getAsString());
                }
            }
        } catch (RuntimeException ignored) {
            // Not JSON: the status says enough
        }
        return new SyncApiException(response.statusCode(), code, missing);
    }

    /** The {@link SyncApiException} or other cause behind a failed future. */
    public static Throwable cause(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
