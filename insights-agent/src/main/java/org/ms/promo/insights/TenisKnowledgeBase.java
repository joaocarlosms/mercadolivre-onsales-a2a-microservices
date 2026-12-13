package org.ms.promo.insights;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Base de conhecimento do RAG de tenis. Le os guias em resources/knowledge/tenis/*.md, quebra
 * cada um por secao ("## ") e guarda os embeddings (Gemini) no PostgreSQL com pgvector.
 *
 * <p>A sincronizacao e incremental: cada trecho tem id estavel (arquivo + secao) e leva nos
 * metadados o hash do proprio texto e do modelo de embedding. Na subida, so os trechos novos ou
 * alterados sao reenviados ao modelo de embedding, e os que sumiram dos guias sao apagados.
 */
@Component
public class TenisKnowledgeBase {

    private static final Logger log = LoggerFactory.getLogger(TenisKnowledgeBase.class);

    /** Valor do metadado "colecao": separa o guia de tenis de outros conteudos na mesma tabela. */
    static final String COLLECTION = "tenis";

    private final VectorStore vectorStore;

    private final JdbcTemplate jdbc;

    private final Resource[] guides;

    private final String table;

    private final String embeddingSignature;

    private volatile boolean synced;

    public TenisKnowledgeBase(VectorStore vectorStore, JdbcTemplate jdbc,
            @Value("classpath*:knowledge/tenis/*.md") Resource[] guides,
            @Value("${spring.ai.vectorstore.pgvector.schema-name}") String schema,
            @Value("${spring.ai.vectorstore.pgvector.table-name}") String table,
            @Value("${spring.ai.google.genai.embedding.text.model}") String embeddingModelName,
            @Value("${spring.ai.google.genai.embedding.text.dimensions}") String dimensions) {
        this.vectorStore = vectorStore;
        this.jdbc = jdbc;
        this.guides = guides;
        this.table = schema + "." + table;
        this.embeddingSignature = embeddingModelName + "/" + dimensions;
    }

    /**
     * Sincroniza na subida para a primeira consulta nao pagar esse tempo. Uma falha aqui (cota
     * de embedding, rede) nao derruba o agente: a sincronizacao e tentada de novo na primeira
     * consulta.
     */
    @EventListener(ApplicationReadyEvent.class)
    void warmUp() {
        try {
            sync();
        }
        catch (RuntimeException ex) {
            log.warn("Guia de tenis ainda nao sincronizado, nova tentativa na primeira consulta: {}",
                    ex.getMessage());
        }
    }

    public List<Document> search(String query, int topK) {
        sync();
        return this.vectorStore.similaritySearch(SearchRequest.builder()
            .query(query)
            .topK(topK)
            .filterExpression("colecao == '" + COLLECTION + "'")
            .build());
    }

    private void sync() {
        if (this.synced) {
            return;
        }
        synchronized (this) {
            if (this.synced) {
                return;
            }
            List<Document> chunks = loadChunks();
            Map<String, String> stored = storedHashes();

            List<Document> changed = chunks.stream()
                .filter(chunk -> !chunk.getMetadata().get("hash").equals(stored.get(chunk.getId())))
                .toList();
            // sai do banco o que mudou (sera regravado) e o que nao existe mais nos guias
            List<String> stale = new ArrayList<>(stored.keySet());
            stale.removeAll(chunks.stream().map(Document::getId).toList());
            changed.stream().map(Document::getId).filter(stored::containsKey).forEach(stale::add);

            if (!stale.isEmpty()) {
                this.vectorStore.delete(stale);
            }
            if (!changed.isEmpty()) {
                this.vectorStore.add(changed);
            }
            log.info("Guia de tenis no pgvector ({}): {} trechos, {} gravados agora, {} removidos", this.table,
                    chunks.size(), changed.size(), stale.size() - (int) changed.stream()
                        .filter(chunk -> stored.containsKey(chunk.getId()))
                        .count());
            this.synced = true;
        }
    }

    /** id -> hash dos trechos do guia que ja estao no banco. */
    private Map<String, String> storedHashes() {
        Map<String, String> stored = new HashMap<>();
        this.jdbc.query("select id::text, metadata->>'hash' from " + this.table + " where metadata->>'colecao' = ?",
                rs -> {
                    stored.put(rs.getString(1), rs.getString(2));
                }, COLLECTION);
        return stored;
    }

    /** Um Document por secao "## " de cada guia, com o titulo do guia e da secao no texto. */
    List<Document> loadChunks() {
        List<Document> chunks = new ArrayList<>();
        Resource[] sorted = this.guides.clone();
        Arrays.sort(sorted, Comparator.comparing(Resource::getFilename));
        for (Resource guide : sorted) {
            String theme = guide.getFilename();
            String section = null;
            StringBuilder body = new StringBuilder();
            for (String line : read(guide).split("\n")) {
                if (line.startsWith("## ")) {
                    addChunk(chunks, guide.getFilename(), theme, section, body);
                    section = line.substring(3).strip();
                }
                else if (line.startsWith("# ")) {
                    theme = line.substring(2).strip();
                }
                else {
                    body.append(line).append('\n');
                }
            }
            addChunk(chunks, guide.getFilename(), theme, section, body);
        }
        if (chunks.isEmpty()) {
            throw new IllegalStateException("Nenhum guia encontrado em classpath:knowledge/tenis/*.md");
        }
        return chunks;
    }

    private void addChunk(List<Document> chunks, String file, String theme, String section, StringBuilder body) {
        String content = body.toString().strip();
        body.setLength(0);
        if (section == null || content.isEmpty()) {
            return;
        }
        String text = theme + " > " + section + "\n\n" + content;
        // id estavel (o pgvector usa UUID) para reconhecer o mesmo trecho entre reinicios
        String id = UUID.nameUUIDFromBytes((COLLECTION + "/" + file + "#" + section).getBytes(StandardCharsets.UTF_8))
            .toString();
        chunks.add(new Document(id, text, Map.of("colecao", COLLECTION, "arquivo", file, "tema", theme, "secao",
                section, "hash", hash(this.embeddingSignature + "\n" + text))));
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12);
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String read(Resource resource) {
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
