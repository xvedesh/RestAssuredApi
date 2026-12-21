package com.auth;

import com.utils.ConfigurationReader;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;

/**
 * Synthetic HS256 tokens built with the sandbox's own mechanism (jsonwebtoken HS256, key = JWT_SECRET of
 * server/index.js). Used for authorization fixtures that the login endpoint cannot produce: a token that is
 * already expired, and a well-formed token signed with a different key. A locally signed, unexpired token is
 * the control case that proves the generator matches the server (otherwise "expired -> 403" would pass even
 * if every locally built token were broken).
 *
 * <p>The default key is the sandbox's public demo key (also the default in server/index.js); it signs mock
 * tokens for this local mock only and is not a credential for any real system. Override with
 * {@code -Djwt.secret} / {@code JWT_SECRET} when the server runs with a different key.</p>
 */
public final class JwtFixtures {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private JwtFixtures() {
    }

    public static String sandboxSecret() {
        String configured = System.getProperty("jwt.secret", System.getenv("JWT_SECRET"));
        return configured != null && !configured.isBlank() ? configured : ConfigurationReader.getProperty("sandboxJwtSecret");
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
