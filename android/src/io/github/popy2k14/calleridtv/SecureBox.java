package io.github.popy2k14.calleridtv;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.text.Normalizer;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts a report with AES-256-GCM. Plain Java, no Android classes.
 * Result: "CID1" + 12 byte nonce + ciphertext with 16 byte tag.
 * Plaintext: 8 byte time (ms) + 2 byte length + content type + form data.
 */
final class SecureBox {
    static final String CONTENT_TYPE = "application/octet-stream";
    private static final byte[] MAGIC = {'C', 'I', 'D', '1'};
    private static final byte[] SALT = {'c', 'a', 'l', 'l', 'e', 'r', '-', 'i', 'd', '-',
        'a', 'n', 'd', 'r', 'o', 'i', 'd', '-', 't', 'v'};
    private static final int ROUNDS = 600000;

    private SecureBox() {}

    /** Slow on purpose, so only call it when the password changes and store the result. */
    static byte[] deriveKey(String password) throws GeneralSecurityException {
        char[] chars = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray();
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(new PBEKeySpec(chars, SALT, ROUNDS, 256)).getEncoded();
    }

    static byte[] seal(byte[] key, String contentType, byte[] body, long timeMs) throws GeneralSecurityException {
        byte[] nonce = new byte[12];
        new SecureRandom().nextBytes(nonce);
        byte[] type = new byte[contentType.length()];
        for (int i = 0; i < type.length; i++) type[i] = (byte) contentType.charAt(i);
        byte[] plain = ByteBuffer.allocate(10 + type.length + body.length)
            .putLong(timeMs).putShort((short) type.length).put(type).put(body).array();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(MAGIC);
        byte[] sealed = c.doFinal(plain);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(MAGIC, 0, MAGIC.length);
        o.write(nonce, 0, nonce.length);
        o.write(sealed, 0, sealed.length);
        return o.toByteArray();
    }
}
