package com.orderflow.common.aws;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;

/**
 * AWS Emulator (S3 + SQS) built from docker/aws-emulator/Dockerfile; there is no public image.
 *
 * <p>TLS: the emulator serves HTTPS with a self-signed certificate regenerated on every start, and the Java SDK
 * ignores AWS_CA_BUNDLE. So after start we copy the emulator's own {@code truststore.p12} (no password) out of the
 * container and point the JVM at it via {@code javax.net.ssl.trustStore}. This works because the test JVM talks
 * only to local containers over plain TCP (Postgres, Kafka) or to this emulator; a JVM-wide trust store keeps the
 * production client code identical (no test-only SSLContext hook). Endpoint must be 127.0.0.1, not localhost
 * (the certificate names the IP).
 *
 * <p>Auth is turned off ({@code --auth off}), so the credentials set below are dummies the SDK merely needs to sign with.
 */
public class AwsEmulatorContainer extends GenericContainer<AwsEmulatorContainer> {

    private static final int PORT = 9297;
    private static final String TRUSTSTORE_IN_CONTAINER = "/home/emulator/.aws/emulator/" + PORT + "/truststore.p12";

    private Path truststore;

    public AwsEmulatorContainer() {
        // Fixed tag and not deleted on exit: the image is 700 MB, so later runs reuse the Docker layer cache.
        super(new ImageFromDockerfile("orderflow-aws-emulator", false)
                .withDockerfile(Path.of("..", "docker", "aws-emulator", "Dockerfile").toAbsolutePath().normalize()));
        withCommand("-p", String.valueOf(PORT), "--auth", "off", "--telemetry", "off");
        addExposedPort(PORT);
    }

    public String endpoint() {
        return "https://127.0.0.1:" + getMappedPort(PORT);
    }

    @Override
    protected void waitUntilContainerStarted() {
        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        Exception last = null;
        while (System.nanoTime() < deadline) {
            try {
                truststore = Files.createTempFile("aws-emulator-truststore", ".p12");
                copyFileFromContainer(TRUSTSTORE_IN_CONTAINER, truststore.toString());
                if (healthy()) {
                    System.setProperty("javax.net.ssl.trustStore", truststore.toString());
                    System.setProperty("javax.net.ssl.trustStoreType", "PKCS12");
                    System.setProperty("javax.net.ssl.trustStorePassword", "");
                    System.setProperty("aws.accessKeyId", "test");
                    System.setProperty("aws.secretAccessKey", "test");
                    return;
                }
            } catch (Exception e) {
                last = e;
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("AWS Emulator not healthy after 90s", last);
    }

    private boolean healthy() throws Exception {
        var keyStore = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(truststore)) {
            keyStore.load(in, null);
        }
        var tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(keyStore);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(null, tmf.getTrustManagers(), null);
        var response = HttpClient.newBuilder().sslContext(ssl).connectTimeout(Duration.ofSeconds(2)).build()
                .send(HttpRequest.newBuilder(URI.create(endpoint() + "/__admin/health")).build(),
                        HttpResponse.BodyHandlers.ofString());
        return response.statusCode() == 200;
    }
}
