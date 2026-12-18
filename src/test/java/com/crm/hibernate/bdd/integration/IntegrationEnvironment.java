package com.crm.hibernate.bdd.integration;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Starts the infrastructure the CRM application needs for integration tests:
 * MongoDB, ActiveMQ, a Eureka discovery server and the trainer-workload service.
 */
final class IntegrationEnvironment implements AutoCloseable {
    private static final String WORKLOAD_REVISION = "63a472607d316c4b7cf01daa17c1c6f1aa211b52";
    // Test-only secret (base64, >= 256 bits). Never reuse outside tests.
    private static final String SERVICE_SECRET =
            "Z3ltLWNybS13b3JrbG9hZC1zZWNyZXQta2V5LW1pbi0yNTYtYml0cy1sb25nLSEhIQ==";

    private static final int WORKLOAD_CONTAINER_PORT = 8081;
    private static final int BROKER_PORT = 61616;
    private static final int DISCOVERY_PORT = 8761;
    private static final String HEALTH_PATH = "/actuator/health";

    private final Network network = Network.newNetwork();
    // Fixed host port so the workload service keeps the same address registered in Eureka
    // after it is stopped and started again during a scenario.
    private final int workloadPort = freePort();

    private final GenericContainer<?> mongo = new GenericContainer<>(DockerImageName.parse("mongo:7"))
            .withNetwork(network)
            .withNetworkAliases("mongo")
            .waitingFor(Wait.forLogMessage(".*Waiting for connections.*", 1))
            .withStartupTimeout(Duration.ofMinutes(2));

    private final GenericContainer<?> broker =
            new GenericContainer<>(DockerImageName.parse("apache/activemq-classic:5.18.6"))
                    .withNetwork(network)
                    .withNetworkAliases("broker")
                    .withExposedPorts(BROKER_PORT)
                    .waitingFor(Wait.forListeningPort())
                    .withStartupTimeout(Duration.ofMinutes(2));

    private final GenericContainer<?> discovery = new GenericContainer<>(discoveryImage())
            .withNetwork(network)
            .withNetworkAliases("discovery")
            .withExposedPorts(DISCOVERY_PORT)
            .withEnv("SERVER_PORT", Integer.toString(DISCOVERY_PORT))
            .waitingFor(Wait.forHttp(HEALTH_PATH).forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(3));

    private final GenericContainer<?> workload = new GenericContainer<>(workloadImage())
            .withNetwork(network)
            .withExposedPorts(WORKLOAD_CONTAINER_PORT)
            .withCreateContainerCmdModifier(command -> command.withPortBindings(
                    new PortBinding(Ports.Binding.bindPort(workloadPort),
                            new ExposedPort(WORKLOAD_CONTAINER_PORT))))
            .withEnv("MONGODB_URI", "mongodb://mongo:27017/workload_test")
            .withEnv("ACTIVEMQ_BROKER_URL", "tcp://broker:" + BROKER_PORT)
            .withEnv("EUREKA_URL", "http://discovery:" + DISCOVERY_PORT + "/eureka/")
            .withEnv("EUREKA_INSTANCE_HOSTNAME", "127.0.0.1")
            .withEnv("EUREKA_INSTANCE_PREFER_IP_ADDRESS", "false")
            .withEnv("EUREKA_INSTANCE_NONSECUREPORT", Integer.toString(workloadPort))
            .withEnv("EUREKA_INSTANCE_LEASE_RENEWAL_INTERVAL_IN_SECONDS", "5")
            .withEnv("EUREKA_CLIENT_REGISTRY_FETCH_INTERVAL_SECONDS", "5")
            .withEnv("WORKLOAD_JWT_SECRET", SERVICE_SECRET)
            .waitingFor(Wait.forHttp(HEALTH_PATH).forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(4));

    static IntegrationEnvironment start() {
        IntegrationEnvironment environment = new IntegrationEnvironment();
        try {
            environment.mongo.start();
            environment.broker.start();
            environment.discovery.start();
            environment.workload.start();
            return environment;
        } catch (RuntimeException | Error failure) {
            environment.close();
            throw failure;
        }
    }

    String brokerUrl() {
        return "tcp://" + broker.getHost() + ":" + broker.getMappedPort(BROKER_PORT);
    }

    String discoveryUrl() {
        return "http://" + discovery.getHost() + ":" + discovery.getMappedPort(DISCOVERY_PORT) + "/eureka/";
    }

    String workloadUrl() {
        return "http://" + workload.getHost() + ":" + workloadPort;
    }

    String serviceSecret() {
        return SERVICE_SECRET;
    }

    void stopWorkload() {
        workload.stop();
    }

    void startWorkload() {
        workload.start();
    }

    /** Stops everything in reverse dependency order; one failing container never blocks the rest. */
    @Override
    public void close() {
        List.of(workload, discovery, broker, mongo).forEach(IntegrationEnvironment::stopQuietly);
        try {
            network.close();
        } catch (RuntimeException ignored) {
            // best-effort cleanup
        }
    }

    private static void stopQuietly(GenericContainer<?> container) {
        try {
            container.stop();
        } catch (RuntimeException ignored) {
            // best-effort cleanup
        }
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot allocate the workload service port", e);
        }
    }

    private static ImageFromDockerfile discoveryImage() {
        return new ImageFromDockerfile()
                .withFileFromPath("pom.xml", Path.of("discovery-server", "pom.xml"))
                .withFileFromPath("src", Path.of("discovery-server", "src"))
                .withDockerfileFromBuilder(builder -> builder
                        .from("maven:3.9.9-eclipse-temurin-17")
                        .workDir("/build")
                        .copy("pom.xml", "pom.xml")
                        .copy("src", "src")
                        .run("mvn -B -q package -DskipTests")
                        .entryPoint("sh", "-c", "exec java -jar /build/target/*.jar")
                        .build());
    }

    private static ImageFromDockerfile workloadImage() {
        return new ImageFromDockerfile()
                .withDockerfileFromBuilder(builder -> builder
                        .from("maven:3.9.9-eclipse-temurin-21")
                        .workDir("/build")
                        .add("https://codeload.github.com/datorogavaa/trainer-workload-service/tar.gz/"
                                + WORKLOAD_REVISION, "/tmp/workload.tar.gz")
                        .run("tar -xzf /tmp/workload.tar.gz --strip-components=1 -C /build")
                        .run("mvn -B -q package -DskipTests")
                        .entryPoint("sh", "-c", "exec java -jar /build/target/*.jar")
                        .build());
    }
}