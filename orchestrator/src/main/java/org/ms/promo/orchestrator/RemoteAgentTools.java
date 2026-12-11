package org.ms.promo.orchestrator;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.ClientEvent;
import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.TaskEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;
import org.a2aproject.sdk.client.config.ClientConfig;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfig;
import org.a2aproject.sdk.client.transport.spi.interceptors.ClientCallContext;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskState;
import org.a2aproject.sdk.spec.TextPart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Tools Spring AI que o LLM do orquestrador usa para delegar trabalho aos microagentes
 * pelo protocolo A2A (JSON-RPC).
 */
@Component
public class RemoteAgentTools {

    private static final Logger log = LoggerFactory.getLogger(RemoteAgentTools.class);

    private final RemoteAgentRegistry registry;

    private final Duration timeout;

    /** Header de autenticacao exigido pelos agentes. */
    private final Map<String, String> authHeaders;

    public RemoteAgentTools(RemoteAgentRegistry registry, OrchestratorProperties properties) {
        this.registry = registry;
        this.timeout = properties.requestTimeout();
        this.authHeaders = Map.of("Authorization", "Bearer " + properties.sharedToken());
    }

    @Tool(description = "Delega uma tarefa a um microagente remoto (protocolo A2A) e devolve a resposta dele. "
            + "A tarefa deve ser autocontida: o agente remoto nao ve a conversa com o usuario.")
    public String enviarTarefaParaAgente(
            @ToolParam(description = "Nome exato do agente, como listado no catalogo de agentes") String nomeDoAgente,
            @ToolParam(description = "Descricao completa da tarefa, com todo o contexto necessario") String tarefa) {

        AgentCard card = this.registry.find(nomeDoAgente).orElse(null);
        if (card == null) {
            return "Agente '%s' nao encontrado ou fora do ar. Agentes disponiveis: %s".formatted(nomeDoAgente,
                    this.registry.agents().stream().map(AgentCard::name).collect(Collectors.joining(", ")));
        }

        log.info("A2A -> '{}': {}", card.name(), tarefa);
        CompletableFuture<String> response = new CompletableFuture<>();
        BiConsumer<ClientEvent, AgentCard> consumer = (event, agentCard) -> onEvent(event, response);

        ClientConfig config = new ClientConfig.Builder().setStreaming(false)
            .setAcceptedOutputModes(List.of("text"))
            .build();

        try (Client client = Client.builder(card)
            .clientConfig(config)
            .withTransport(JSONRPCTransport.class, new JSONRPCTransportConfig())
            .addConsumer(consumer)
            .streamingErrorHandler(response::completeExceptionally)
            .build()) {

            client.sendMessage(A2A.toUserMessage(tarefa), new ClientCallContext(Map.of(), this.authHeaders));
            String answer = response.get(this.timeout.toSeconds(), TimeUnit.SECONDS);
            log.info("A2A <- '{}': {} caracteres", card.name(), answer.length());
            return answer;
        }
        catch (TimeoutException ex) {
            return "O agente '%s' nao respondeu em %d segundos.".formatted(card.name(), this.timeout.toSeconds());
        }
        catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return "A chamada ao agente '%s' foi interrompida.".formatted(card.name());
        }
        catch (Exception ex) {
            log.warn("Falha na chamada A2A para '{}'", card.name(), ex);
            this.registry.evict(card); // forca nova descoberta na proxima tentativa
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            return "Falha ao falar com o agente '%s': %s".formatted(card.name(), cause.getMessage());
        }
    }

    /** Completa a resposta quando chega uma mensagem direta ou uma task em estado final. */
    private static void onEvent(ClientEvent event, CompletableFuture<String> response) {
        if (event instanceof MessageEvent messageEvent) {
            response.complete(text(messageEvent.getMessage().parts()));
            return;
        }
        Task task = switch (event) {
            case TaskEvent taskEvent -> taskEvent.getTask();
            case TaskUpdateEvent updateEvent -> updateEvent.getTask();
            default -> null;
        };
        if (task == null || task.status() == null || !task.status().state().isFinal()) {
            return;
        }
        StringBuilder text = new StringBuilder();
        if (task.artifacts() != null) {
            task.artifacts().forEach(artifact -> text.append(text(artifact.parts())));
        }
        if (text.isEmpty() && task.status().message() != null) {
            text.append(text(task.status().message().parts()));
        }
        if (task.status().state() != TaskState.TASK_STATE_COMPLETED) {
            text.insert(0, "[tarefa terminou em " + task.status().state() + "] ");
        }
        response.complete(text.toString());
    }

    private static String text(List<Part<?>> parts) {
        if (parts == null) {
            return "";
        }
        return parts.stream()
            .filter(TextPart.class::isInstance)
            .map(part -> ((TextPart) part).text())
            .collect(Collectors.joining("\n"));
    }
}
