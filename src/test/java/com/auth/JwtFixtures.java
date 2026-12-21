package com.auth;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Synthetic HS256 tokens built with the sandbox's own mechanism (jsonwebtoken HS256, key = JWT_SECRET of
 * server/index.js). Used for authorization fixtures that the login endpoint cannot produce: a token that is
 * already expired, and a well-formed token signed with a different key. A locally signed, unexpired token is
 * the control case that proves the generator matches the server (otherwise "expired -> 403" would pass even
 * if every locally built token were broken).
 *
 * <p>Key lookup: {@code -Djwt.secret}, then env {@code JWT_SECRET} (scripts/run-suite.mjs generates a random key
 * per run and passes it to both the server and Maven), then the sandbox-only default that server/index.js has
 * contained since the baseline. That default is read from the server source, so the key exists in one place
 * only; it signs mock tokens for this local sandbox and is not a credential for any real system.</p>
 */
public final class JwtFixtures {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private JwtFixtures() {
    }

    private static final Path SERVER_SOURCE = Paths.get("server", "index.js");
    private static final Pattern DEFAULT_KEY = Pattern.compile("process\\.env\\.JWT_SECRET\\s*\\|\\|\\s*'([0-9a-f]{32,})'");

    public static String sandboxSecret() {
        String configured = System.getProperty("jwt.secret", System.getenv("JWT_SECRET"));
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        try {
            Matcher m = DEFAULT_KEY.matcher(new String(Files.readAllBytes(SERVER_SOURCE), StandardCharsets.UTF_8));
            if (m.find()) {
                return m.group(1);
            }
        } catch (IOException ignored) {
            // fall through to the error below
        }
        throw new IllegalStateException("No sandbox JWT key: pass -Djwt.secret (or JWT_SECRET) with the key the sandbox runs with,"
                + " or run from the repository root so the default can be read from " + SERVER_SOURCE);
    }

    /** Token valid for one more hour, signed with the sandbox key (control case). */
    public static String validToken(String subject) {
        long now = Instant.now().getEpochSecond();
        return sign(subject, now - 60, now + 3600, sandboxSecret());
    }

    /** Token whose exp is one hour in the past, otherwise valid (correct key, correct structure). */
    public static String expiredToken(String subject) {
        long now = Instant.now().getEpochSecond();
        return sign(subject, now - 7200, now - 3600, sandboxSecret());
    }

    /** Unexpired, well-formed token signed with a key the server does not know. */
    public static String wrongKeyToken(String subject) {
        long now = Instant.now().getEpochSecond();
        return sign(subject, now - 60, now + 3600, "not-the-sandbox-key-" + subject);
    }

    static String sign(String subject, long issuedAt, long expiresAt, String secret) {
        String header = B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = B64.encodeToString(("{\"sub\":\"" + subject + "\",\"iat\":" + issuedAt + ",\"exp\":" + expiresAt + "}")
                .getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + payload;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return signingInput + "." + B64.encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    /** Decodes the payload of a JWT (no verification) for claim assertions. */
    public static String payloadJson(String jwt) {
        String[] parts = jwt.split("\\.");
        if (parts.length != 3) {
            throw new AssertionError("Not a JWT (expected 3 dot-separated parts): " + jwt.length() + " chars");
        }
        return new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
    }
}
