package org.ms.promo.orchestrator;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.spec.AgentCard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Descobre os microagentes pelos seus Agent Cards. A descoberta e preguicosa e repetida
 * para os agentes ainda nao encontrados, entao o orquestrador sobe mesmo que algum agente
 * esteja fora do ar e passa a enxerga-lo assim que ele voltar.
 */
@Component
public class RemoteAgentRegistry {

    private static final Logger log = LoggerFactory.getLogger(RemoteAgentRegistry.class);

    private final List<String> agentUrls;

    /** url -> card */
    private final Map<String, AgentCard> cardsByUrl = new ConcurrentHashMap<>();

    public RemoteAgentRegistry(OrchestratorProperties properties) {
        this.agentUrls = properties.agentUrls();
    }

    /** Agent Cards disponiveis agora (tenta de novo os que ainda nao responderam). */
    public Collection<AgentCard> agents() {
        for (String url : this.agentUrls) {
            this.cardsByUrl.computeIfAbsent(url, RemoteAgentRegistry::fetchCard);
        }
        return new ArrayList<>(this.cardsByUrl.values());
    }

    public Optional<AgentCard> find(String agentName) {
        return agents().stream().filter(card -> card.name().equalsIgnoreCase(agentName.strip())).findFirst();
    }

    /** Esquece o card para que seja buscado de novo (ex.: agente caiu ou mudou). */
    public void evict(AgentCard card) {
        this.cardsByUrl.values().removeIf(cached -> cached.name().equals(card.name()));
    }

    /** Catalogo em texto para o system prompt do orquestrador. */
    public String describeAgents() {
        return agents().stream().map(card -> {
            String skills = card.skills()
                .stream()
                .map(skill -> "    - %s: %s".formatted(skill.name(), skill.description()))
                .collect(Collectors.joining("\n"));
            return "- %s: %s\n  Skills:\n%s".formatted(card.name(), card.description(), skills);
        }).collect(Collectors.joining("\n"));
    }

    private static AgentCard fetchCard(String url) {
        try {
            AgentCard card = A2A.getAgentCard(url);
            log.info("Agente A2A descoberto: '{}' em {}", card.name(), url);
            return card;
        }
        catch (Exception ex) {
            log.warn("Nao foi possivel ler o Agent Card em {}: {}", url, ex.getMessage());
            return null; // computeIfAbsent nao guarda null: tenta de novo na proxima chamada
        }
    }
}
