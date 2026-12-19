package at.fhtw.swen3.paperless_genai_worker;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class GenaiWorker {
    private static final Logger log = LoggerFactory.getLogger(GenaiWorker.class);
    private final SummaryGenerator generator;
    private final SummaryPublisher publisher;

    public GenaiWorker(SummaryGenerator generator, SummaryPublisher publisher) {
        this.generator = generator;
        this.publisher = publisher;
    }

    @RabbitListener(queues = "${paperless.genai.queue}")
    public void process(Message message) {
        String id;
        String text;
        try {
            var p = message.getMessageProperties();
            id = (String) p.getHeaders().get("documentId");
            if (!UUID.fromString(id).toString().equals(id) || !"text/plain".equals(p.getContentType())
                    || !"1".equals(p.getHeaders().get("schemaVersion"))) {
                throw new IllegalArgumentException("Invalid OCR result metadata");
            }
            text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(message.getBody())).toString();
        } catch (RuntimeException | CharacterCodingException ex) {
            log.warn("Rejected invalid GenAI message");
            throw new AmqpRejectAndDontRequeueException("Invalid GenAI message", ex);
        }
        log.info("Generating summary for document {} ({} characters)", id, text.length());
        String summary = generator.summarize(text);
        publisher.publish(id, summary);
        log.info("Summary for document {} published ({} characters)", id, summary.length());
    }
}
