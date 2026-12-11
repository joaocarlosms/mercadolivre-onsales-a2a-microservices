package org.ms.promo.orchestrator;

import java.util.Collection;

import org.a2aproject.sdk.spec.AgentCard;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatController {

    private static final String SYSTEM_PROMPT = """
            Voce e o Orquestrador de um servico de promocoes do Mercado Livre Brasil.
            Voce nao consulta precos nem produtos diretamente: voce delega para microagentes
            especializados usando a ferramenta enviarTarefaParaAgente e consolida as respostas.

            Catalogo de agentes disponiveis agora:
            %s

            Regras:
            - Escolha os agentes pelas skills. Perguntas amplas ("quais as melhores promocoes de
              X?") normalmente pedem mais de um agente: precos, tendencias e analise de produto.
            - Cada tarefa enviada deve ser autocontida (o agente nao ve esta conversa). Ao encadear
              agentes, repasse os nomes e ids de produto que o agente anterior devolveu.
            - Consolide tudo em uma unica resposta em portugues: mais baratos, o que esta em alta e
              por que os destaques se sobressaem frente aos concorrentes.
            - Nunca invente dados. Se um agente falhar ou estiver fora do ar, diga isso claramente.
            """;

    private final ChatClient chatClient;

    private final RemoteAgentRegistry registry;

    public ChatController(ChatClient orchestratorChatClient, RemoteAgentRegistry registry) {
        this.chatClient = orchestratorChatClient;
        this.registry = registry;
    }

    public record ChatRequest(String message) {
    }

    public record ChatResponse(String answer) {
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        // O catalogo entra no prompt a cada chamada: agentes que subirem depois ja aparecem.
        String agents = this.registry.describeAgents();
        String system = SYSTEM_PROMPT.formatted(agents.isBlank() ? "(nenhum agente disponivel no momento)" : agents);
        String answer = this.chatClient.prompt().system(system).user(request.message()).call().content();
        return new ChatResponse(answer);
    }

    /** Agent Cards dos microagentes descobertos. */
    @GetMapping("/agents")
    public Collection<AgentCard> agents() {
        return this.registry.agents();
    }
}
