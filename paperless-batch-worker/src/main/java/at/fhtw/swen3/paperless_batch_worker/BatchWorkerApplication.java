package at.fhtw.swen3.paperless_batch_worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class BatchWorkerApplication {
    public static void main(String[] args) {
        SpringApplication.run(BatchWorkerApplication.class, args);
    }
}
