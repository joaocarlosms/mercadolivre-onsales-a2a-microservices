package org.ms.promo.orchestrator;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Orquestrador (cliente A2A): recebe a pergunta do usuario, decide quais microagentes
 * acionar e consolida as respostas.
 */
@SpringBootApplication
@EnableConfigurationProperties(OrchestratorProperties.class)
public class OrchestratorApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrchestratorApplication.class, args);
    }

    /** As tools de delegacao A2A ficam disponiveis em todo prompt do orquestrador. */
    @Bean
    ChatClient orchestratorChatClient(ChatClient.Builder builder, RemoteAgentTools remoteAgentTools) {
        return builder.defaultTools(remoteAgentTools).build();
    }
}
