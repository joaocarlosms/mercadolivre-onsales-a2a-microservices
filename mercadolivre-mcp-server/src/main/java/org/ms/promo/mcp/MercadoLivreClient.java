package org.ms.promo.mcp;

import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.DefaultUriBuilderFactory;
import org.springframework.web.util.UriBuilder;

/**
 * Cliente HTTP fino da API do Mercado Livre. Erros nao viram excecao: voltam como JSON
 * {"erro": ...} para que o agente consiga explicar o problema (ex.: token ausente).
 */
@Component
public class MercadoLivreClient {

    private static final Logger log = LoggerFactory.getLogger(MercadoLivreClient.class);

    private final RestClient restClient;

    private final MercadoLivreProperties properties;

    /** Catalogo ficticio; so existe quando mercadolivre.mock=true. */
    private final MockCatalog mockCatalog;

    public MercadoLivreClient(MercadoLivreProperties properties) {
        this.properties = properties;
        this.mockCatalog = properties.mock() ? new MockCatalog() : null;
        if (properties.mock()) {
            log.warn("ML_MOCK=true: respondendo com o catalogo FICTICIO de mock/catalog.json, sem chamar o Mercado Livre.");
        }
        RestClient.Builder builder = RestClient.builder().baseUrl(properties.apiBaseUrl());
        if (properties.hasToken()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.accessToken());
        }
        else if (!properties.mock()) {
            log.warn("ML_ACCESS_TOKEN nao definido: a maioria dos endpoints do Mercado Livre respondera 401/403.");
        }
        this.restClient = builder.build();
    }

    public String siteId() {
        return this.properties.siteId();
    }

    public JsonNode get(Function<UriBuilder, java.net.URI> uri) {
        if (this.mockCatalog != null) {
            return this.mockCatalog.respond(uri.apply(new DefaultUriBuilderFactory().builder()));
        }
        try {
            JsonNode body = this.restClient.get().uri(uri).retrieve().body(JsonNode.class);
            return body != null ? body : JsonNodeFactory.instance.objectNode();
        }
        catch (RestClientResponseException ex) {
            log.warn("Mercado Livre respondeu {}: {}", ex.getStatusCode().value(), ex.getResponseBodyAsString());
            return error("Mercado Livre respondeu HTTP " + ex.getStatusCode().value()
                    + (this.properties.hasToken() ? "" : " (ML_ACCESS_TOKEN nao configurado no servidor MCP)"),
                    ex.getResponseBodyAsString());
        }
        catch (Exception ex) {
            log.warn("Falha ao chamar o Mercado Livre", ex);
            return error("Falha ao chamar o Mercado Livre: " + ex.getMessage(), null);
        }
    }

    private static ObjectNode error(String message, String detail) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("erro", message);
        if (detail != null && !detail.isBlank()) {
            node.put("detalhe", detail.length() > 500 ? detail.substring(0, 500) : detail);
        }
        return node;
    }
}
