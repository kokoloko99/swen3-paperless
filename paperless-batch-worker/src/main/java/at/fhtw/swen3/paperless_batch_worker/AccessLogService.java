package at.fhtw.swen3.paperless_batch_worker;

import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.UUID;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

@Service
public class AccessLogService {
    private final JdbcTemplate jdbc;

    public AccessLogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(rollbackFor = Exception.class)
    public void importFile(Path file) throws Exception {
        var factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var root = factory.newDocumentBuilder().parse(file.toFile()).getDocumentElement();
        String source = root.getAttribute("sourceSystem");
        if (!root.getTagName().equals("accessLogs") || source.isBlank()) {
            throw new IllegalArgumentException("Expected accessLogs with sourceSystem");
        }

        int count = 0;
        for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node.getNodeType() == Node.COMMENT_NODE ||
                    (node.getNodeType() == Node.TEXT_NODE && node.getTextContent().isBlank())) continue;
            if (!(node instanceof Element entry) || !entry.getTagName().equals("access") || entry.hasChildNodes()) {
                throw new IllegalArgumentException("Expected an empty access element");
            }
            jdbc.update("""
                    INSERT INTO batch.access_log (source_system, document_id, accessed_at, action)
                    VALUES (?, ?, ?, ?)
                    """, source, UUID.fromString(entry.getAttribute("documentId")),
                    OffsetDateTime.parse(entry.getAttribute("timestamp")), entry.getAttribute("action"));
            count++;
        }
        if (count == 0) throw new IllegalArgumentException("Empty access log");
    }
}
