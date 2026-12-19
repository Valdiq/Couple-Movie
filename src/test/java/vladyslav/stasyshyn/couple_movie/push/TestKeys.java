package vladyslav.stasyshyn.couple_movie.push;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/** F-05: throwaway P-256 key pairs made at test time, in the base64url forms browsers and VAPID use. Never real keys. */
public final class TestKeys {

    public final KeyPair pair;
    /** Uncompressed point, 65 bytes, base64url. */
    public final String publicKey;
    /** 32-byte scalar, base64url. */
    public final String privateKey;

    private TestKeys(KeyPair pair) {
        this.pair = pair;
        ECPublicKey pub = (ECPublicKey) pair.getPublic();
        byte[] point = new byte[65];
        point[0] = 0x04;
        System.arraycopy(fixed(pub.getW().getAffineX()), 0, point, 1, 32);
        System.arraycopy(fixed(pub.getW().getAffineY()), 0, point, 33, 32);
        this.publicKey = b64(point);
        this.privateKey = b64(fixed(((ECPrivateKey) pair.getPrivate()).getS()));
    }

    public static TestKeys generate() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"));
            return new TestKeys(gen.generateKeyPair());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A browser's 16-byte auth secret. */
    public static String authSecret() {
        byte[] b = new byte[16];
        new java.security.SecureRandom().nextBytes(b);
        return b64(b);
    }

    static byte[] fixed(BigInteger n) {
        byte[] raw = n.toByteArray();
        byte[] out = new byte[32];
        int len = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - len, out, 32 - len, len);
        return out;
    }

    static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
