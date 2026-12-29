package com.sobolarent.platform.antivirus;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

/**
 * Talks to the ClamAV daemon (clamd) over TCP with its INSTREAM command: no files on disk, no extra
 * library. Send {@code zINSTREAM\0}, then the bytes in chunks each prefixed by its 4-byte big-endian
 * length, then a zero length; clamd answers {@code stream: OK}, {@code stream: <signature> FOUND} or
 * {@code ... ERROR}, ended by {@code \0}.
 *
 * <p>clamd refuses streams over its StreamMaxLength (25 MB by default); uploads are at most 15 MB.
 */
public class ClamAvScanner implements MalwareScanner {

    private static final int CHUNK = 64 * 1024;

    private final String host;
    private final int port;
    private final Duration timeout;

    public ClamAvScanner(String host, int port, Duration timeout) {
        this.host = Objects.requireNonNull(host, "host");
        this.port = port;
        this.timeout = Objects.requireNonNull(timeout, "timeout");
    }

    @Override
    public Verdict scan(byte[] bytes) {
        String reply;
        try (Socket socket = connect();
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                InputStream in = socket.getInputStream()) {
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int offset = 0; offset < bytes.length; offset += CHUNK) {
                int length = Math.min(CHUNK, bytes.length - offset);
                out.writeInt(length);
                out.write(bytes, offset, length);
            }
            out.writeInt(0);
            out.flush();
            reply = readReply(in);
        } catch (IOException ex) {
            throw new ScannerUnavailableException("ClamAV could not be reached", ex);
        }
        return interpret(reply);
    }

    private Socket connect() throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), (int) Math.min(timeout.toMillis(), 5_000));
            socket.setSoTimeout((int) timeout.toMillis());
            return socket;
        } catch (IOException ex) {
            socket.close();
            throw ex;
        }
    }

    static Verdict interpret(String reply) {
        String answer = reply.startsWith("stream: ") ? reply.substring("stream: ".length()) : reply;
        if (answer.equals("OK")) {
            return Verdict.CLEAN;
        }
        if (answer.endsWith(" FOUND")) {
            return Verdict.infected(
                    answer.substring(0, answer.length() - " FOUND".length()).trim());
        }
        throw new ScannerUnavailableException("ClamAV answered: " + reply, null);
    }

    private static String readReply(InputStream in) throws IOException {
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1 && b != 0) {
            reply.write(b);
            if (reply.size() > 1024) {
                break;
            }
        }
        return reply.toString(StandardCharsets.US_ASCII).trim();
    }
}
