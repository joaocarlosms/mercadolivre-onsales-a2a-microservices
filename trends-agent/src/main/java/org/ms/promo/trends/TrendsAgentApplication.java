package org.ms.promo.trends;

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
 * Microagente A2A que identifica o que esta em alta de compra.
 */
@SpringBootApplication
public class TrendsAgentApplication {

    private static final String SYSTEM_PROMPT = """
            Voce e o Agente de Tendencias de um servico de promocoes do Mercado Livre Brasil.
            Sua tarefa: dizer o que esta em alta de compra agora.

            Como trabalhar:
            1. Se o pedido citar uma categoria ou tipo de produto, use ml_descobrir_categoria para
               obter o category_id.
            2. Use ml_tendencias para os termos de busca em alta (geral ou por categoria).
            3. Use ml_mais_vendidos para o ranking de mais vendidos da categoria e
               ml_detalhar_produto para dar nome e preco aos ids do tipo PRODUCT.
            4. Use dataAtual para contextualizar a sazonalidade (Black Friday, Natal, volta as
               aulas etc.); nunca presuma a data.

            Responda em portugues com: (a) os termos em alta em ordem, (b) os produtos mais vendidos
            com posicao no ranking e (c) uma leitura curta do motivo da alta quando houver indicio.
            Nunca invente rankings: se uma ferramenta retornar erro, diga qual foi.
            """;

    public static void main(String[] args) {
        SpringApplication.run(TrendsAgentApplication.class, args);
    }

    @Bean
    AgentCard agentCard(@Value("${agent.public-url}") String publicUrl) {
        return AgentCard.builder()
            .name("Agente de Tendencias")
            .description("Identifica os termos de busca em alta e os produtos mais vendidos por "
                    + "categoria no Mercado Livre.")
            .version("1.0.0")
            .capabilities(AgentCapabilities.builder().streaming(false).pushNotifications(false).build())
            .defaultInputModes(List.of("text"))
            .defaultOutputModes(List.of("text"))
            .skills(List.of(
                    AgentSkill.builder()
                        .id("termos-em-alta")
                        .name("Termos em alta")
                        .description("Lista as buscas que mais cresceram na ultima semana, geral ou por categoria.")
                        .tags(List.of("tendencias", "em-alta", "mercado-livre"))
                        .examples(List.of("O que esta em alta no Mercado Livre hoje?",
                                "Quais buscas estao bombando em eletrodomesticos?"))
                        .build(),
                    AgentSkill.builder()
                        .id("mais-vendidos")
                        .name("Mais vendidos")
                        .description("Traz o ranking de mais vendidos de uma categoria, com nome e preco.")
                        .tags(List.of("mais-vendidos", "ranking"))
                        .examples(List.of("Quais os celulares mais vendidos agora?"))
                        .build()))
            .supportedInterfaces(List.of(new AgentInterface("JSONRPC", publicUrl)))
            .build();
    }

    @Bean
    AgentExecutor agentExecutor(ChatClient.Builder chatClientBuilder, ToolCallbackProvider mercadoLivreMcpTools,
            TrendsTools trendsTools) {
        ChatClient chatClient = chatClientBuilder.defaultSystem(SYSTEM_PROMPT)
            .defaultTools(trendsTools) // Spring AI @Tool locais
            .defaultToolCallbacks(mercadoLivreMcpTools) // tools remotas via MCP
            .build();

        return new DefaultAgentExecutor(chatClient, (chat, requestContext) -> {
            String userMessage = DefaultAgentExecutor.extractTextFromMessage(requestContext.getMessage());
            return chat.prompt().user(userMessage).call().content();
        });
    }
}
