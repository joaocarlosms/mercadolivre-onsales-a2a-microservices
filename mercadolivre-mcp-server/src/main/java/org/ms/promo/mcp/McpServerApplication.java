package org.ms.promo.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Servidor MCP (Streamable HTTP em /mcp) que expoe a API publica do Mercado Livre
 * como ferramentas para os microagentes.
 */
@SpringBootApplication
@EnableConfigurationProperties(MercadoLivreProperties.class)
public class McpServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(McpServerApplication.class, args);
    }

    /** Os metodos @Tool de {@link MercadoLivreTools} viram tools MCP. */
    @Bean
    ToolCallbackProvider mercadoLivreToolCallbacks(MercadoLivreTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }
}
