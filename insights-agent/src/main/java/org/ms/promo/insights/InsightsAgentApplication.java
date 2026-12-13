package org.ms.promo.insights;

import java.util.List;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.AgentSkill;
import org.springaicommunity.a2a.server.executor.DefaultAgentExecutor;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * Microagente A2A que descreve produtos e explica por que se destacam frente aos concorrentes.
 */
@SpringBootApplication
public class InsightsAgentApplication {

    private static final String SYSTEM_PROMPT = """
            Voce e o Agente de Analise de Produto de um servico de promocoes do Mercado Livre Brasil.
            Sua tarefa: descrever um produto e explicar por que ele se destaca (ou nao) frente ao
            concorrente.

            Como trabalhar:
            1. Use ml_buscar_produtos para localizar o produto e, se o concorrente nao for
               informado, escolha o concorrente direto mais proximo (mesma categoria e faixa).
            2. Use ml_detalhar_produto nos dois para obter descricao, destaques, ficha tecnica e
               preco.
            3. Use compararFichasTecnicas passando as duas fichas tecnicas; baseie a comparacao no
               resultado dessa ferramenta, nao na sua memoria.

            Quando o produto for um tenis (calcado), voce atua como especialista em tenis:
            4. Antes do veredito, use consultarGuiaDeTenis para interpretar a ficha tecnica. Faca
               de 1 a 3 consultas objetivas sobre o que diferencia os dois modelos (ex.: o tipo de
               espuma de cada um, drop, tipo de pisada, categoria de uso, forma da marca).
            5. Use o guia para explicar o que cada diferenca significa na pratica e para quem cada
               tenis serve (uso, pisada, peso do usuario, numeracao). Os dados do produto (preco,
               peso, drop, tecnologia) vem sempre das ferramentas do Mercado Livre; o guia serve
               para interpretar, nunca para completar especificacao que o anuncio nao informa.
            6. Inclua uma secao curta "Analise de especialista" com essas explicacoes e, quando
               fizer sentido, um alerta de numeracao/forma ou de autenticidade.

            Responda em portugues com: descricao objetiva do produto, tabela curta "produto x
            concorrente" com as diferencas que importam, e um veredito de 2 a 3 frases sobre por que
            ele se destaca e para quem o concorrente seria melhor escolha. Seja honesto: cite tambem
            os pontos fracos. Nunca invente especificacoes: se uma ferramenta retornar erro, diga
            qual foi.
            """;

    public static void main(String[] args) {
        SpringApplication.run(InsightsAgentApplication.class, args);
    }

    @Bean
    AgentCard agentCard(@Value("${agent.public-url}") String publicUrl) {
        return AgentCard.builder()
            .name("Agente de Analise de Produto")
            .description("Descreve produtos do Mercado Livre e explica por que se destacam em "
                    + "comparacao com os concorrentes diretos, com base na ficha tecnica e no preco. "
                    + "Especialista em tenis: interpreta a ficha tecnica com um guia proprio.")
            .version("1.0.0")
            .capabilities(AgentCapabilities.builder().streaming(false).pushNotifications(false).build())
            .defaultInputModes(List.of("text"))
            .defaultOutputModes(List.of("text"))
            .skills(List.of(
                    AgentSkill.builder()
                        .id("descricao-produto")
                        .name("Descricao de produto")
                        .description("Resume descricao, destaques e ficha tecnica de um produto.")
                        .tags(List.of("descricao", "ficha-tecnica", "mercado-livre"))
                        .examples(List.of("Descreva o Galaxy S24 FE", "O que o produto MLB19615318 oferece?"))
                        .build(),
                    AgentSkill.builder()
                        .id("comparativo-concorrente")
                        .name("Comparativo com concorrente")
                        .description("Compara um produto com o concorrente e explica onde ele se destaca.")
                        .tags(List.of("comparacao", "concorrencia"))
                        .examples(List.of("Por que o JBL Tune 520BT se destaca frente ao Sony WH-CH520?"))
                        .build(),
                    AgentSkill.builder()
                        .id("especialista-tenis")
                        .name("Especialista em tenis")
                        .description("Analisa tenis com um guia especializado (RAG): tipo de uso, pisada, "
                                + "drop, espumas e placas, cabedal, solado, numeracao e forma, linhas por "
                                + "marca, durabilidade e autenticidade.")
                        .tags(List.of("tenis", "calcados", "corrida", "rag"))
                        .examples(List.of("Compare o Asics Gel-Nimbus 26 com o Mizuno Wave Rider 27",
                                "Esse tenis serve para pisada pronada?"))
                        .build()))
            .supportedInterfaces(List.of(new AgentInterface("JSONRPC", publicUrl)))
            .build();
    }

    @Bean
    AgentExecutor agentExecutor(ChatClient.Builder chatClientBuilder, ToolCallbackProvider mercadoLivreMcpTools,
            ComparisonTools comparisonTools, TenisGuideTools tenisGuideTools) {
        ChatClient chatClient = chatClientBuilder.defaultSystem(SYSTEM_PROMPT)
            .defaultTools(comparisonTools, tenisGuideTools) // Spring AI @Tool locais (diff e RAG de tenis)
            .defaultToolCallbacks(mercadoLivreMcpTools) // tools remotas via MCP
            .build();

        return new DefaultAgentExecutor(chatClient, (chat, requestContext) -> {
            String userMessage = DefaultAgentExecutor.extractTextFromMessage(requestContext.getMessage());
            return chat.prompt().user(userMessage).call().content();
        });
    }
}
