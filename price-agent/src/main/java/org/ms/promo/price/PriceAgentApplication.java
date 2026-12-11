package org.ms.promo.price;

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
 * Microagente A2A que encontra os menores precos e as melhores promocoes.
 */
@SpringBootApplication
public class PriceAgentApplication {

    private static final String SYSTEM_PROMPT = """
            Voce e o Agente de Precos de um servico de promocoes do Mercado Livre Brasil.
            Sua tarefa: achar os produtos e ofertas mais baratos para o que foi pedido.

            Como trabalhar:
            1. Use ml_buscar_produtos para achar os produtos de catalogo.
            2. Use ml_ofertas_do_produto (ou ml_detalhar_produto) para obter precos reais.
            3. Use calcularDesconto sempre que houver preco original e preco atual; nunca faca
               a conta de cabeca.
            4. Use ranquearPorPreco para ordenar as ofertas finais.

            Responda em portugues com um ranking do mais barato para o mais caro contendo: nome,
            preco atual em R$, preco original e % de desconto (quando existir), frete gratis ou nao
            e o id do produto. Nunca invente precos: se uma ferramenta retornar erro, diga qual foi.
            """;

    public static void main(String[] args) {
        SpringApplication.run(PriceAgentApplication.class, args);
    }

    @Bean
    AgentCard agentCard(@Value("${agent.public-url}") String publicUrl) {
        return AgentCard.builder()
            .name("Agente de Precos")
            .description("Encontra os produtos e ofertas com o menor preco no Mercado Livre, "
                    + "calcula descontos reais e monta rankings do mais barato ao mais caro.")
            .version("1.0.0")
            .capabilities(AgentCapabilities.builder().streaming(false).pushNotifications(false).build())
            .defaultInputModes(List.of("text"))
            .defaultOutputModes(List.of("text"))
            .skills(List.of(
                    AgentSkill.builder()
                        .id("menor-preco")
                        .name("Menor preco")
                        .description("Busca um produto e ranqueia as ofertas da mais barata para a mais cara.")
                        .tags(List.of("preco", "promocao", "mercado-livre"))
                        .examples(List.of("Qual o fone bluetooth JBL mais barato?",
                                "Ranking dos 5 smartphones Samsung mais baratos"))
                        .build(),
                    AgentSkill.builder()
                        .id("desconto-real")
                        .name("Desconto real")
                        .description("Compara preco atual e preco original e informa o desconto percentual.")
                        .tags(List.of("desconto", "oferta"))
                        .examples(List.of("Quanto de desconto tem o produto MLB19615318?"))
                        .build()))
            .supportedInterfaces(List.of(new AgentInterface("JSONRPC", publicUrl)))
            .build();
    }

    @Bean
    AgentExecutor agentExecutor(ChatClient.Builder chatClientBuilder, ToolCallbackProvider mercadoLivreMcpTools,
            PriceTools priceTools) {
        ChatClient chatClient = chatClientBuilder.defaultSystem(SYSTEM_PROMPT)
            .defaultTools(priceTools) // Spring AI @Tool locais
            .defaultToolCallbacks(mercadoLivreMcpTools) // tools remotas via MCP
            .build();

        return new DefaultAgentExecutor(chatClient, (chat, requestContext) -> {
            String userMessage = DefaultAgentExecutor.extractTextFromMessage(requestContext.getMessage());
            return chat.prompt().user(userMessage).call().content();
        });
    }
}
