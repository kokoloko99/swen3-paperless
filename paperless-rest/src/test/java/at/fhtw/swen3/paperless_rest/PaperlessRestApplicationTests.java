package at.fhtw.swen3.paperless_rest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

// Prüft, ob die Spring-Anwendung mit ihrer Konfiguration geladen werden kann.
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@org.testcontainers.junit.jupiter.Testcontainers
class PaperlessRestApplicationTests {

    @org.testcontainers.junit.jupiter.Container
    @org.springframework.boot.testcontainers.service.connection.ServiceConnection
    static org.testcontainers.containers.PostgreSQLContainer<?> postgres =
            new org.testcontainers.containers.PostgreSQLContainer<>("postgres:16");

    // Prüft, dass der Spring-Kontext ohne Startfehler erstellt wird.
	@Test
	void contextLoads() {
	}

}
