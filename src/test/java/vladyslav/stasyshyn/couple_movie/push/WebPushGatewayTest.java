package vladyslav.stasyshyn.couple_movie.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.math.BigInteger;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * F-05: the real gateway against a local stand-in push service. The browser side is played by this test: it
 * decrypts the body (RFC 8291 / RFC 8188 aes128gcm) with its own throwaway keys, so the library really produced a
 * payload a browser can read, and checks the VAPID header (RFC 8292) names our key and the push service origin.
 */
class WebPushGatewayTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void encryptsForTheBrowserAndSignsWithVapid() throws Exception {
        TestKeys vapid = TestKeys.generate();
        TestKeys browser = TestKeys.generate();
        String auth = TestKeys.authSecret();
        AtomicReference<Map<String, List<String>>> headers = new AtomicReference<>();
        AtomicReference<byte[]> body = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/push/abc", exchange -> {
            headers.set(exchange.getRequestHeaders());
            body.set(exchange.getRequestBody().readAllBytes());
            exchange.sendResponseHeaders(201, -1);
            exchange.close();
        });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/push/abc";

        WebPushGateway gateway = new WebPushGateway(props(vapid.publicKey, vapid.privateKey));
        byte[] payload = "{\"type\":\"LIVE_MATCH\"}".getBytes(StandardCharsets.UTF_8);
        int status = gateway.send(new PushGateway.Target(endpoint, browser.publicKey, auth), payload,
                Duration.ofHours(12), "match1");

        assertThat(status).isEqualTo(201);
        Map<String, List<String>> h = headers.get();
        assertThat(h.get("Content-encoding")).containsExactly("aes128gcm");
        assertThat(h.get("Ttl")).containsExactly("43200");
        assertThat(h.get("Urgency")).containsExactly("high");
        assertThat(h.get("Topic")).containsExactly("match1");
        String authorization = h.get("Authorization").get(0);
        assertThat(authorization).startsWith("vapid t=").contains("k=" + vapid.publicKey);
        String jwt = authorization.substring("vapid t=".length(), authorization.indexOf(','));
        JsonNode claims = new ObjectMapper().readTree(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
        // The audience is the push service origin (the library leaves out the port; real push services use 443).
        assertThat(claims.get("aud").asText()).isEqualTo("http://127.0.0.1");
        assertThat(claims.get("sub").asText()).isEqualTo("mailto:test@example.com");

        assertThat(decrypt(body.get(), browser, Base64.getUrlDecoder().decode(auth))).isEqualTo(payload);
    }

    @Test
    void reportsThePushServiceStatus() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(410, -1);
            exchange.close();
        });
        server.start();
        TestKeys vapid = TestKeys.generate();
        WebPushGateway gateway = new WebPushGateway(props(vapid.publicKey, vapid.privateKey));
        int status = gateway.send(new PushGateway.Target("http://127.0.0.1:" + server.getAddress().getPort() + "/gone",
                TestKeys.generate().publicKey, TestKeys.authSecret()), new byte[]{1}, Duration.ofMinutes(1), null);
        assertThat(status).isEqualTo(410);
    }

    @Test
    void aMismatchedKeyPairFailsAtStartupAndNoKeysMeansOff() throws Exception {
        assertThatThrownBy(() -> new WebPushGateway(props(TestKeys.generate().publicKey, TestKeys.generate().privateKey)))
                .isInstanceOf(Exception.class);
        WebPushGateway off = new WebPushGateway(props("", ""));
        assertThatThrownBy(() -> off.send(new PushGateway.Target("https://fcm.googleapis.com/x", "a", "b"),
                new byte[0], Duration.ZERO, null)).isInstanceOf(IllegalStateException.class);
    }

    static PushProperties props(String publicKey, String privateKey) {
        return new PushProperties(publicKey, privateKey, publicKey.isEmpty() ? "" : "mailto:test@example.com",
                List.of("fcm.googleapis.com"), 10, Duration.ofHours(12), Duration.ofSeconds(5), false);
    }

    /** RFC 8291 decryption as a browser does it, using only the JDK. */
    private static byte[] decrypt(byte[] message, TestKeys browser, byte[] authSecret) throws Exception {
        ByteBuffer buf = ByteBuffer.wrap(message);
        byte[] salt = new byte[16];
        buf.get(salt);
        buf.getInt(); // record size
        byte[] serverKey = new byte[buf.get() & 0xff];
        buf.get(serverKey);
        byte[] ciphertext = new byte[buf.remaining()];
        buf.get(ciphertext);

        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(browser.pair.getPrivate());
        ka.doPhase(publicKey(serverKey), true);
        byte[] ecdh = ka.generateSecret();

        byte[] browserKey = Base64.getUrlDecoder().decode(browser.publicKey);
        byte[] prkKey = hmac(authSecret, ecdh);
        byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), browserKey, serverKey, new byte[]{1});
        byte[] ikm = hmac(prkKey, keyInfo);
        byte[] prk = hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), new byte[]{1})), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), new byte[]{1})), 12);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] plain = cipher.doFinal(ciphertext);
        int end = plain.length - 1;
        while (end >= 0 && plain[end] == 0) {
            end--;
        }
        assertThat(plain[end]).as("last-record padding delimiter").isEqualTo((byte) 2);
        return Arrays.copyOf(plain, end);
    }

    private static PublicKey publicKey(byte[] point) throws Exception {
        AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec spec = params.getParameterSpec(ECParameterSpec.class);
        ECPoint w = new ECPoint(new BigInteger(1, Arrays.copyOfRange(point, 1, 33)),
                new BigInteger(1, Arrays.copyOfRange(point, 33, 65)));
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, spec));
    }

    private static byte[] hmac(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int i = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, i, p.length);
            i += p.length;
        }
        return out;
    }
}
