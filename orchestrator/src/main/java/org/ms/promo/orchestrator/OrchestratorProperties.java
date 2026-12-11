package org.ms.promo.orchestrator;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "orchestrator")
public record OrchestratorProperties(List<String> agentUrls, Duration requestTimeout, String sharedToken) {

    public OrchestratorProperties {
        agentUrls = agentUrls != null ? List.copyOf(agentUrls) : List.of();
        if (sharedToken == null || sharedToken.isBlank()) {
            throw new IllegalArgumentException(
                    "orchestrator.shared-token nao configurado: defina A2A_SHARED_TOKEN com o mesmo valor dos agentes");
        }
        requestTimeout = requestTimeout != null ? requestTimeout : Duration.ofSeconds(180);
    }
}
