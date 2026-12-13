# A2A Promoções — microagentes Spring AI para o Mercado Livre

Um orquestrador (cliente A2A) delega perguntas sobre promoções a três microagentes (servidores A2A).
Os agentes buscam os dados no Mercado Livre por meio de um servidor MCP.

```
                         POST /chat
                             │
                    ┌────────▼────────┐
                    │  orchestrator   │  :8080   cliente A2A + @Tool enviarTarefaParaAgente
                    └─┬──────┬──────┬─┘
            A2A (JSON-RPC) — descoberta via /.well-known/agent-card.json
        ┌─────────────┘      │      └──────────────┐
┌───────▼──────┐    ┌────────▼─────┐    ┌──────────▼─────┐
│ price-agent  │    │ trends-agent │    │ insights-agent │
│   :10001     │    │   :10002     │    │    :10003      │
└───────┬──────┘    └────────┬─────┘    └──────────┬─────┘
        └────────────── MCP (Streamable HTTP) ─────┘
                    ┌────────▼────────────────┐
                    │ mercadolivre-mcp-server │  :8090/mcp  →  api.mercadolibre.com
                    └─────────────────────────┘
```

| Módulo | Porta | Papel | Tools Spring AI locais |
|---|---|---|---|
| `orchestrator` | 8080 | Escolhe os agentes pelas skills dos Agent Cards e consolida as respostas | `enviarTarefaParaAgente` |
| `price-agent` | 10001 | Menor preço e desconto real | `calcularDesconto`, `ranquearPorPreco` |
| `trends-agent` | 10002 | Termos em alta e mais vendidos | `dataAtual` |
| `insights-agent` | 10003 | Descrição do produto e comparativo com o concorrente | `compararFichasTecnicas` |
| `mercadolivre-mcp-server` | 8090 | Expõe a API do Mercado Livre como tools MCP | — |
| `agent-security` | — | Biblioteca: filtro de token compartilhado aplicado aos três agentes | — |

Tools MCP: `ml_descobrir_categoria`, `ml_buscar_produtos`, `ml_detalhar_produto`,
`ml_ofertas_do_produto`, `ml_tendencias`, `ml_mais_vendidos`.

## Pré-requisitos

- Java 21 e Maven 3.8+
- `GEMINI_API_KEY` — chave do Gemini (Google AI Studio), usada pelo orquestrador e pelos três agentes
- `A2A_SHARED_TOKEN` — segredo compartilhado entre o orquestrador e os agentes (mesmo valor em todos);
  sem ele nem os agentes nem o orquestrador sobem
- `ML_ACCESS_TOKEN` — access token OAuth de uma aplicação criada em
  <https://developers.mercadolivre.com.br>. Sem ele só `ml_descobrir_categoria` funciona;
  os demais endpoints do Mercado Livre respondem 401/403.

## Como rodar

```bash
mvn -DskipTests package

export GEMINI_API_KEY=...
export ML_ACCESS_TOKEN=...
export A2A_SHARED_TOKEN=$(openssl rand -hex 32)   # mesmo valor para agentes e orquestrador

# 0) banco vetorial do RAG de tenis (PostgreSQL + pgvector), usado pelo insights-agent
docker compose up -d

# 1) o servidor MCP precisa estar no ar antes dos agentes
java -jar mercadolivre-mcp-server/target/mercadolivre-mcp-server-1.0-SNAPSHOT.jar &

# 2) os microagentes
java -jar price-agent/target/price-agent-1.0-SNAPSHOT.jar &
java -jar trends-agent/target/trends-agent-1.0-SNAPSHOT.jar &
java -jar insights-agent/target/insights-agent-1.0-SNAPSHOT.jar &

# 3) o orquestrador (pode subir em qualquer ordem: ele redescobre agentes a cada chamada)
java -jar orchestrator/target/orchestrator-1.0-SNAPSHOT.jar &
```

## Como usar

```bash
# pergunta ao orquestrador
curl -s localhost:8080/chat -H 'Content-Type: application/json' \
  -d '{"message":"Quais as melhores promoções de fone bluetooth? Qual o mais barato, o que está em alta e por que o destaque é melhor que o concorrente?"}'

# Agent Cards descobertos pelo orquestrador
curl -s localhost:8080/agents

# Agent Card de um agente
curl -s localhost:10001/.well-known/agent-card.json
```

## Configuração

| Variável | Padrão | Onde |
|---|---|---|
| `GEMINI_MODEL` | `gemini-3.6-flash` | orquestrador e agentes |
| `ML_MOCK` | `false` | servidor MCP: `true` responde com um catálogo fictício (`mock/catalog.json`), sem chamar o Mercado Livre nem exigir `ML_ACCESS_TOKEN` |
| `GEMINI_EMBEDDING_MODEL` | `gemini-embedding-001` | insights-agent (embeddings do RAG de tênis) |
| `PGVECTOR_HOST`, `PGVECTOR_PORT`, `PGVECTOR_DB`, `PGVECTOR_USER`, `PGVECTOR_PASSWORD` | `localhost`, `5433`, `promo_rag`, `promo`, `promo` | insights-agent e `docker-compose.yml` (banco vetorial do RAG) |
| `ML_MCP_URL` | `http://localhost:8090` | agentes |
| `AGENT_PUBLIC_URL` | `http://localhost:<porta>` | agentes (URL publicada no Agent Card) |
| `PRICE_AGENT_URL`, `TRENDS_AGENT_URL`, `INSIGHTS_AGENT_URL` | `http://localhost:1000x` | orquestrador |

Para trocar de marketplace (ex.: Argentina), mude `mercadolivre.site-id` no servidor MCP.

## RAG de tênis (insights-agent)

O agente de análise de produto é especialista em tênis. Os guias ficam em
`insights-agent/src/main/resources/knowledge/tenis/*.md` (tipos e usos, pisada e geometria,
amortecimento, materiais, numeração, tecnologias por marca, durabilidade, autenticidade e critérios
de comparação). Cada seção `## ` vira um trecho, e o embedding de cada um (Gemini, 1536 dimensões)
fica no PostgreSQL com pgvector, na tabela `vector_store`, com índice HNSW e distância de cosseno.

O agente consulta o guia pela tool local `consultarGuiaDeTenis` quando o produto analisado é um
tênis, e usa os trechos para interpretar a ficha técnica; os dados do produto continuam vindo das
tools do Mercado Livre.

O banco sobe com `docker compose up -d` (imagem `pgvector/pgvector:pg17`, porta 5433 no host) e
precisa estar no ar antes do insights-agent, que cria a extensão e a tabela na primeira subida.

A sincronização é incremental: cada trecho tem id estável e guarda o hash do próprio texto. Na
subida, só os trechos novos ou alterados são enviados ao modelo de embedding, e os que saíram dos
guias são apagados; reiniciar sem mudanças não gasta cota. Para ampliar o conhecimento, edite ou
acrescente arquivos `.md` nessa pasta e recompile o módulo.

A coluna `embedding` é `vector(1536)`. Para mudar a dimensão, ajuste os dois `dimensions` do
`application.yml` e recrie a tabela (`drop table vector_store`).

## Segurança

Os agentes só aceitam chamadas com `Authorization: Bearer <A2A_SHARED_TOKEN>`; qualquer outra
recebe HTTP 401. O orquestrador envia esse header em toda delegação. Apenas o Agent Card
(`/.well-known/agent-card.json` e `/card`) é público, para permitir a descoberta.

A checagem é feita por um filtro HTTP (`agent-security`), e não por um `TaskAuthorizationProvider`
do SDK A2A: no spring-ai-a2a 0.4.0 o provider registrado é descartado na inicialização. Por isso
`a2a.authorization.required` fica em `false` nos agentes — a autenticação acontece antes de a
requisição chegar ao SDK.

O que continua aberto: o token trafega em texto puro se você não usar HTTPS entre os serviços, e
o orquestrador (`/chat`) e o servidor MCP (`:8090`) não têm autenticação.

## Versões

Spring Boot 4.1.1 · Spring AI 2.0.1 · spring-ai-a2a 0.4.0 · A2A Java SDK 1.4.0.Final
