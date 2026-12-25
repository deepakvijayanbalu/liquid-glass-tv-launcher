package com.gathin.tvhome;

import android.content.Context;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Cipher;

/**
 * Pure-Java local loopback ADB client (127.0.0.1:5555) for on-TV hardware-level D-Pad & text injection.
 * Uses a persistent 2048-bit RSA keypair stored in app-private storage; once the user clicks
 * "Always allow" once on the TV prompt, all future connections authenticate silently with zero Mac needed.
 */
final class LocalAdbClient {

    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;

    private static final int A_VERSION = 0x01000000;
    private static final int MAX_PAYLOAD = 256 * 1024;
    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    // Standard DER DigestInfo prefix for SHA-1 (PKCS#1 v1.5)
    private static final byte[] SHA1_DIGEST_PREFIX = new byte[]{
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private final Context ctx;
    private final Object lock = new Object();
    private final AtomicInteger localIdSeq = new AtomicInteger(1);

    private KeyPair keyPair;
    private byte[] adbPublicKey;
    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private volatile boolean connected;
    private volatile boolean waitingForApproval;

    LocalAdbClient(Context context) {
        this.ctx = context.getApplicationContext();
    }

    boolean isConnected() {
        return connected && socket != null && !socket.isClosed();
    }

    boolean isWaitingForApproval() {
        return waitingForApproval;
    }

    private void ensureKeys() throws Exception {
        if (keyPair != null && adbPublicKey != null) return;
        File privFile = new File(ctx.getFilesDir(), "tvremote_adb.priv");
        File pubFile = new File(ctx.getFilesDir(), "tvremote_adb.pub");
        if (privFile.exists() && pubFile.exists()) {
            try {
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(privFile)));
                RSAPublicKey pub = (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(readAll(pubFile)));
                keyPair = new KeyPair(pub, priv);
            } catch (Exception ignored) {
                keyPair = null;
            }
        }
        if (keyPair == null) {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            keyPair = gen.generateKeyPair();
            writeAll(privFile, keyPair.getPrivate().getEncoded());
            writeAll(pubFile, keyPair.getPublic().getEncoded());
        }
        adbPublicKey = encodeAdbPublicKey((RSAPublicKey) keyPair.getPublic());
    }

    /** Connects to 127.0.0.1:5555. If promptIfNeeded is false, only succeeds if already authorized. */
    boolean connect(boolean promptIfNeeded) {
        synchronized (lock) {
            if (isConnected()) return true;
            closeQuietly();
            try {
                ensureKeys();
                Socket s = new Socket();
                s.connect(new InetSocketAddress("127.0.0.1", 5555), 1500);
                s.setSoTimeout(promptIfNeeded ? 25000 : 2000);
                s.setTcpNoDelay(true);
                socket = s;
                in = new DataInputStream(s.getInputStream());
                out = s.getOutputStream();

                sendPacket(A_CNXN, A_VERSION, MAX_PAYLOAD, "host::cleanyourtv\0".getBytes(StandardCharsets.UTF_8));
                boolean sentSig = false;
                for (int step = 0; step < 6; step++) {
                    Packet p = readPacket();
                    if (p == null) break;
                    if (p.cmd == A_CNXN) {
                        connected = true;
                        waitingForApproval = false;
                        socket.setSoTimeout(5000);
                        return true;
                    }
                    if (p.cmd == A_AUTH && p.arg0 == AUTH_TOKEN) {
                        if (!sentSig) {
                            byte[] sig = signToken(p.data);
                            sendPacket(A_AUTH, AUTH_SIGNATURE, 0, sig);
                            sentSig = true;
                        } else if (promptIfNeeded) {
                            waitingForApproval = true;
                            sendPacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, adbPublicKey);
                        } else {
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            waitingForApproval = false;
            closeQuietly();
            return false;
        }
    }

    /** Executes an ADB shell command on 127.0.0.1:5555 and returns stdout bytes, or null on failure. */
    byte[] shellBytes(String cmd, int timeoutMs) {
        synchronized (lock) {
            if (!isConnected() && !connect(false)) return null;
            try {
                socket.setSoTimeout(timeoutMs);
                int localId = localIdSeq.incrementAndGet();
                byte[] dest = ("shell:" + cmd + "\0").getBytes(StandardCharsets.UTF_8);
                sendPacket(A_OPEN, localId, 0, dest);

                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                int remoteId = 0;
                long deadline = System.currentTimeMillis() + timeoutMs;
                while (System.currentTimeMillis() < deadline) {
                    Packet p = readPacket();
                    if (p == null) {
                        closeQuietly();
                        return null;
                    }
                    if (p.arg1 != localId) continue;
                    if (p.cmd == A_OKAY) {
                        remoteId = p.arg0;
                    } else if (p.cmd == A_WRTE) {
                        remoteId = p.arg0;
                        if (p.data != null && p.data.length > 0) buf.write(p.data);
                        sendPacket(A_OKAY, localId, remoteId, null);
                    } else if (p.cmd == A_CLSE) {
                        if (remoteId != 0) sendPacket(A_CLSE, localId, remoteId, null);
                        return buf.toByteArray();
                    }
                }
                return buf.toByteArray();
            } catch (Exception e) {
                closeQuietly();
                return null;
            }
        }
    }

    boolean shell(String cmd) {
        return shellBytes(cmd, 4000) != null;
    }

    void closeQuietly() {
        connected = false;
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
        socket = null;
        in = null;
        out = null;
    }

    private byte[] signToken(byte[] token) throws Exception {
        byte[] digestInfo = new byte[SHA1_DIGEST_PREFIX.length + token.length];
        System.arraycopy(SHA1_DIGEST_PREFIX, 0, digestInfo, 0, SHA1_DIGEST_PREFIX.length);
        System.arraycopy(token, 0, digestInfo, SHA1_DIGEST_PREFIX.length, token.length);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, keyPair.getPrivate());
        return cipher.doFinal(digestInfo);
    }

    private static byte[] encodeAdbPublicKey(RSAPublicKey pub) {
        final int words = 64; // 2048 bits / 32
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger r = BigInteger.ONE.shiftLeft(words * 32);
        BigInteger rr = r.multiply(r).mod(n);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));

        ByteBuffer bb = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(words);
        bb.putInt(n0inv.intValue());

        BigInteger rem = n;
        for (int i = 0; i < words; i++) {
            bb.putInt(rem.and(BigInteger.valueOf(0xFFFFFFFFL)).intValue());
            rem = rem.shiftRight(32);
        }
        rem = rr;
        for (int i = 0; i < words; i++) {
            bb.putInt(rem.and(BigInteger.valueOf(0xFFFFFFFFL)).intValue());
            rem = rem.shiftRight(32);
        }
        bb.putInt(pub.getPublicExponent().intValue());

        String b64 = Base64.encodeToString(bb.array(), Base64.NO_WRAP);
        return (b64 + " cleanyourtv@lumio\0").getBytes(StandardCharsets.UTF_8);
    }

    private void sendPacket(int cmd, int arg0, int arg1, byte[] data) throws IOException {
        int len = data == null ? 0 : data.length;
        int sum = 0;
        if (data != null) {
            for (byte b : data) sum += (b & 0xFF);
        }
        ByteBuffer hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(cmd);
        hdr.putInt(arg0);
        hdr.putInt(arg1);
        hdr.putInt(len);
        hdr.putInt(sum);
        hdr.putInt(cmd ^ 0xFFFFFFFF);
        out.write(hdr.array());
        if (data != null && len > 0) out.write(data);
        out.flush();
    }

    private Packet readPacket() throws IOException {
        byte[] hdr = new byte[24];
        in.readFully(hdr);
        ByteBuffer bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN);
        int cmd = bb.getInt();
        int arg0 = bb.getInt();
        int arg1 = bb.getInt();
        int len = bb.getInt();
        bb.getInt(); // checksum
        bb.getInt(); // magic
        byte[] data = len > 0 ? new byte[len] : new byte[0];
        if (len > 0) in.readFully(data);
        return new Packet(cmd, arg0, arg1, data);
    }

    private static byte[] readAll(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static void writeAll(File f, byte[] data) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
    }

    private static final class Packet {
        final int cmd, arg0, arg1;
        final byte[] data;
        Packet(int cmd, int arg0, int arg1, byte[] data) {
            this.cmd = cmd;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }
}
