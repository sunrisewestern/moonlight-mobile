package com.limelight.backup;

import com.limelight.R;
import com.limelight.utils.LocalizedException;

import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator;
import org.bouncycastle.crypto.params.KeyParameter;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts backups with a password. After a magic number and the salt there are chunks of up to 1 MiB with
 * their length and IV. The number of a chunk and whether it is the last one are authenticated, so that a file
 * whose chunks were reordered or cut off is not accepted.
 */
final class BackupCrypto {
    private static final byte[] MAGIC = "MMBK1".getBytes(StandardCharsets.US_ASCII);
    private static final int ITERATIONS = 210_000;
    private static final int CHUNK = 1 << 20;
    private static final int TAG = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private BackupCrypto() {
    }

    static boolean isEncrypted(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            byte[] start = new byte[MAGIC.length];
            return readFully(in, start) == MAGIC.length && Arrays.equals(start, MAGIC);
        }
    }

    static void encrypt(File plain, File encrypted, String password) throws IOException {
        byte[] salt = random(16);
        SecretKeySpec key = key(password, salt);
        try (InputStream in = new BufferedInputStream(new FileInputStream(plain));
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(encrypted)))) {
            out.write(MAGIC);
            out.write(salt);
            byte[] chunk = new byte[CHUNK];
            byte[] next = new byte[CHUNK];
            int length = readFully(in, chunk);
            for (long index = 0; ; index++) {
                int nextLength = length == CHUNK ? readFully(in, next) : 0;
                boolean last = nextLength == 0;
                byte[] iv = random(12);
                byte[] content = cipher(Cipher.ENCRYPT_MODE, key, iv, index, last).doFinal(chunk, 0, length);
                out.writeInt(content.length);
                out.write(iv);
                out.write(content);
                if (last) {
                    return;
                }
                byte[] swap = chunk;
                chunk = next;
                next = swap;
                length = nextLength;
            }
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /** Fails with {@link R.string#backup_wrong_password} if the password is wrong or the file is damaged. */
    static void decrypt(File encrypted, File plain, String password) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(encrypted)));
             FileOutputStream out = new FileOutputStream(plain)) {
            byte[] start = new byte[MAGIC.length];
            in.readFully(start);
            if (!Arrays.equals(start, MAGIC)) {
                throw new LocalizedException(R.string.backup_not_a_backup);
            }
            byte[] salt = new byte[16];
            in.readFully(salt);
            SecretKeySpec key = key(password, salt);
            boolean last = false;
            for (long index = 0; !last; index++) {
                int length = in.readInt();
                if (length < TAG || length > CHUNK + TAG) {
                    throw new LocalizedException(R.string.backup_wrong_password);
                }
                byte[] iv = new byte[12];
                in.readFully(iv);
                byte[] content = new byte[length];
                in.readFully(content);
                in.mark(1);
                last = in.read() < 0;
                if (!last) {
                    in.reset();
                }
                out.write(cipher(Cipher.DECRYPT_MODE, key, iv, index, last).doFinal(content));
            }
        } catch (EOFException | BadPaddingException e) { // the base class of a wrong tag
            throw new LocalizedException(R.string.backup_wrong_password);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    private static Cipher cipher(int mode, SecretKeySpec key, byte[] iv, long index, boolean last) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(8 * TAG, iv));
        cipher.updateAAD(ByteBuffer.allocate(9).putLong(index).put((byte) (last ? 1 : 0)).array());
        return cipher;
    }

    /** Java's own implementation of this function is missing before Android 8. */
    private static SecretKeySpec key(String password, byte[] salt) {
        PKCS5S2ParametersGenerator generator = new PKCS5S2ParametersGenerator(new SHA256Digest());
        generator.init(password.getBytes(StandardCharsets.UTF_8), salt, ITERATIONS);
        return new SecretKeySpec(((KeyParameter) generator.generateDerivedParameters(256)).getKey(), "AES");
    }

    private static byte[] random(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static int readFully(InputStream in, byte[] buffer) throws IOException {
        int length = 0;
        while (length < buffer.length) {
            int count = in.read(buffer, length, buffer.length - length);
            if (count < 0) {
                break;
            }
            length += count;
        }
        return length;
    }
}
