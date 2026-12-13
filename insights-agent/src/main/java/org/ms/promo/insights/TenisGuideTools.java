package org.ms.promo.insights;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Tool local de RAG: busca no guia de tenis (pgvector) os trechos mais proximos da pergunta. E uma tool
 * (e nao um advisor em toda chamada) para o agente so consultar o guia quando o produto for
 * um tenis.
 */
@Component
public class TenisGuideTools {

    private static final Logger log = LoggerFactory.getLogger(TenisGuideTools.class);

    private final TenisKnowledgeBase knowledgeBase;

    private final int topK;

    public TenisGuideTools(TenisKnowledgeBase knowledgeBase, @Value("${insights.rag.top-k}") int topK) {
        this.knowledgeBase = knowledgeBase;
        this.topK = topK;
    }

    public record Trecho(String tema, String secao, String conteudo, double relevancia) {
    }

    public record Consulta(List<Trecho> trechos, String erro) {
    }

    @Tool(description = "Consulta o guia especializado de tenis (calcados): tipos e usos, pisada, drop, "
            + "espumas e tecnologias de amortecimento, placas, cabedal, solado, numeracao e forma, "
            + "tecnologias e linhas por marca, durabilidade, cuidados, autenticidade e criterios de "
            + "comparacao. Devolve os trechos mais relevantes. Use sempre que o produto analisado "
            + "for um tenis, para interpretar a ficha tecnica.")
    public Consulta consultarGuiaDeTenis(@ToolParam(
            description = "Pergunta objetiva em portugues, ex.: 'diferenca entre espuma PEBA e EVA' "
                    + "ou 'tenis de estabilidade para pisada pronada'") String pergunta) {
        try {
            List<Trecho> trechos = this.knowledgeBase.search(pergunta, this.topK)
                .stream()
                .map(doc -> new Trecho(String.valueOf(doc.getMetadata().get("tema")),
                        String.valueOf(doc.getMetadata().get("secao")), doc.getText(),
                        doc.getScore() != null ? Math.round(doc.getScore() * 100) / 100.0 : 0))
                .toList();
            log.info("Guia de tenis <- '{}': {}", pergunta, trechos.stream().map(Trecho::secao).toList());
            return new Consulta(trechos, null);
        }
        catch (RuntimeException ex) {
            log.warn("Falha ao consultar o guia de tenis", ex);
            return new Consulta(List.of(), "Guia de tenis indisponivel: " + ex.getMessage());
        }
    }
}
