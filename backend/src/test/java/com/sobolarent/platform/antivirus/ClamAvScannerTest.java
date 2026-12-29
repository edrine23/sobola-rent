package com.sobolarent.platform.antivirus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/** The INSTREAM protocol against a local stand-in for clamd (no 1.5 GB daemon needed). */
class ClamAvScannerTest {

    /** Accepts one connection, reads the INSTREAM upload, answers {@code reply}. @return what was received */
    private static CompletableFuture<byte[]> fakeClamd(ServerSocket server, String reply) {
        return CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept();
                    DataInputStream in = new DataInputStream(socket.getInputStream())) {
                byte[] command = new byte["zINSTREAM\0".length()];
                in.readFully(command);
                assertThat(new String(command, StandardCharsets.US_ASCII)).isEqualTo("zINSTREAM\0");
                ByteArrayOutputStream received = new ByteArrayOutputStream();
                int length;
                while ((length = in.readInt()) > 0) {
                    byte[] chunk = new byte[length];
                    in.readFully(chunk);
                    received.write(chunk);
                }
                socket.getOutputStream().write((reply + "\0").getBytes(StandardCharsets.US_ASCII));
                return received.toByteArray();
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
    }

    @Test
    void cleanBytesAreStreamedInChunksAndReportedClean() throws Exception {
        byte[] payload = new byte[200_000]; // more than three 64 KB chunks
        payload[150_000] = 42;
        try (ServerSocket server = new ServerSocket(0)) {
            CompletableFuture<byte[]> received = fakeClamd(server, "stream: OK");

            MalwareScanner.Verdict verdict =
                    new ClamAvScanner("127.0.0.1", server.getLocalPort(), Duration.ofSeconds(5)).scan(payload);

            assertThat(verdict.infected()).isFalse();
            assertThat(received.get()).isEqualTo(payload);
        }
    }

    @Test
    void aFoundSignatureIsReportedByName() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            fakeClamd(server, "stream: Win.Test.EICAR_HDB-1 FOUND");

            MalwareScanner.Verdict verdict = new ClamAvScanner(
                            "127.0.0.1", server.getLocalPort(), Duration.ofSeconds(5))
                    .scan("x".getBytes(StandardCharsets.US_ASCII));

            assertThat(verdict.infected()).isTrue();
            assertThat(verdict.signature()).isEqualTo("Win.Test.EICAR_HDB-1");
        }
    }

    @Test
    void anErrorOrAnUnreachableDaemonMeansNoVerdict() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            fakeClamd(server, "INSTREAM size limit exceeded. ERROR");
            ClamAvScanner scanner = new ClamAvScanner("127.0.0.1", server.getLocalPort(), Duration.ofSeconds(5));
            assertThatThrownBy(() -> scanner.scan(new byte[10])).isInstanceOf(ScannerUnavailableException.class);
        }
        int closedPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }
        ClamAvScanner nobody = new ClamAvScanner("127.0.0.1", closedPort, Duration.ofSeconds(2));
        assertThatThrownBy(() -> nobody.scan(new byte[10])).isInstanceOf(ScannerUnavailableException.class);
    }

    @Test
    void theDevScannerKnowsOnlyTheEicarTestFile() {
        DevMalwareScanner dev = new DevMalwareScanner();
        byte[] eicar = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*"
                .getBytes(StandardCharsets.US_ASCII);

        assertThat(dev.scan(eicar).infected()).isTrue();
        assertThat(dev.scan("hello".getBytes(StandardCharsets.US_ASCII)).infected())
                .isFalse();
        dev.setAvailable(false);
        assertThatThrownBy(() -> dev.scan(eicar)).isInstanceOf(ScannerUnavailableException.class);
    }
}
