package at.fhtw.swen3.paperless_genai_worker;

public interface SummaryPublisher {
    void publish(String documentId, String summary);
}
