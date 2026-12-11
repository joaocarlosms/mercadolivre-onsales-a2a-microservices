package org.ms.promo.mcp;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Tools MCP sobre a API do Mercado Livre. As respostas sao enxugadas (sem fotos, sem
 * metadados internos) para nao gastar contexto do modelo a toa.
 */
@Component
public class MercadoLivreTools {

    private static final int MAX_LIMIT = 20;

    private final MercadoLivreClient client;

    public MercadoLivreTools(MercadoLivreClient client) {
        this.client = client;
    }

    @Tool(name = "ml_descobrir_categoria",
            description = "Descobre o category_id do Mercado Livre (ex.: MLB1055) a partir de um termo livre. "
                    + "Use antes de consultar tendencias ou mais vendidos de uma categoria.")
    public String descobrirCategoria(@ToolParam(description = "Termo de busca, ex.: 'smartphone'") String termo) {
        return this.client.get(uri -> uri.path("/sites/{site}/domain_discovery/search")
            .queryParam("q", termo)
            .queryParam("limit", 4)
            .build(this.client.siteId())).toString();
    }

    @Tool(name = "ml_buscar_produtos",
            description = "Busca produtos de catalogo ativos no Mercado Livre por palavra-chave. "
                    + "Retorna id de catalogo (ex.: MLB123), nome e atributos principais. "
                    + "Para precos use ml_ofertas_do_produto com o id retornado.")
    public String buscarProdutos(@ToolParam(description = "Palavras-chave, ex.: 'fone bluetooth jbl'") String termo,
            @ToolParam(description = "Quantidade maxima de resultados (1 a 20)", required = false) Integer limite) {
        JsonNode body = this.client.get(uri -> uri.path("/products/search")
            .queryParam("status", "active")
            .queryParam("site_id", this.client.siteId())
            .queryParam("q", termo)
            .queryParam("limit", clamp(limite))
            .build());
        if (body.has("erro")) {
            return body.toString();
        }
        ArrayNode produtos = JsonNodeFactory.instance.arrayNode();
        for (JsonNode result : body.path("results")) {
            ObjectNode produto = produtos.addObject();
            copy(result, produto, "id", "name", "domain_id", "catalog_product_id");
            produto.set("atributos", slimAttributes(result.path("attributes"), 8));
        }
        return produtos.toString();
    }

    @Tool(name = "ml_detalhar_produto",
            description = "Detalha um produto de catalogo: nome, descricao curta, destaques, ficha tecnica "
                    + "e a oferta vencedora (buy box) com preco atual e preco original.")
    public String detalharProduto(@ToolParam(description = "Id de catalogo, ex.: MLB19615318") String produtoId) {
        JsonNode body = this.client.get(uri -> uri.path("/products/{id}").build(produtoId));
        if (body.has("erro")) {
            return body.toString();
        }
        ObjectNode produto = JsonNodeFactory.instance.objectNode();
        copy(body, produto, "id", "name", "family_name", "permalink", "domain_id", "status");
        produto.put("descricao", body.path("short_description").path("content").asString(""));
        ArrayNode destaques = produto.putArray("destaques");
        for (JsonNode feature : body.path("main_features")) {
            destaques.add(feature.path("text").asString(""));
        }
        produto.set("ficha_tecnica", slimAttributes(body.path("attributes"), 30));
        produto.set("oferta_vencedora", slimOffer(body.path("buy_box_winner")));
        return produto.toString();
    }

    @Tool(name = "ml_ofertas_do_produto",
            description = "Lista as ofertas (anuncios de vendedores concorrentes) de um produto de catalogo, "
                    + "com preco, preco original, frete gratis e condicao. Use para achar o menor preco.")
    public String ofertasDoProduto(@ToolParam(description = "Id de catalogo, ex.: MLB19615318") String produtoId,
            @ToolParam(description = "Quantidade maxima de ofertas (1 a 20)", required = false) Integer limite) {
        JsonNode body = this.client
            .get(uri -> uri.path("/products/{id}/items").queryParam("limit", clamp(limite)).build(produtoId));
        if (body.has("erro")) {
            return body.toString();
        }
        ArrayNode ofertas = JsonNodeFactory.instance.arrayNode();
        for (JsonNode result : body.path("results")) {
            ofertas.add(slimOffer(result));
        }
        return ofertas.toString();
    }

    @Tool(name = "ml_tendencias",
            description = "Retorna os termos de busca em alta no Mercado Livre (os que mais cresceram na ultima "
                    + "semana). Sem categoria, traz as tendencias gerais do site.")
    public String tendencias(@ToolParam(description = "category_id opcional, ex.: MLB1055",
            required = false) String categoriaId) {
        boolean hasCategory = categoriaId != null && !categoriaId.isBlank();
        JsonNode body = this.client.get(uri -> hasCategory
                ? uri.path("/trends/{site}/{category}").build(this.client.siteId(), categoriaId)
                : uri.path("/trends/{site}").build(this.client.siteId()));
        if (body.has("erro")) {
            return body.toString();
        }
        ArrayNode termos = JsonNodeFactory.instance.arrayNode();
        int posicao = 1;
        for (JsonNode trend : body) {
            ObjectNode termo = termos.addObject();
            termo.put("posicao", posicao++);
            copy(trend, termo, "keyword", "url");
        }
        return termos.toString();
    }

    @Tool(name = "ml_mais_vendidos",
            description = "Retorna o ranking dos mais vendidos de uma categoria do Mercado Livre. Cada entrada "
                    + "traz posicao, id e tipo (PRODUCT = id de catalogo, ITEM = anuncio). "
                    + "Use ml_detalhar_produto nos ids do tipo PRODUCT.")
    public String maisVendidos(@ToolParam(description = "category_id, ex.: MLB1055") String categoriaId) {
        JsonNode body = this.client
            .get(uri -> uri.path("/highlights/{site}/category/{category}").build(this.client.siteId(), categoriaId));
        if (body.has("erro")) {
            return body.toString();
        }
        return body.path("content").toString();
    }

    private static int clamp(Integer limite) {
        return limite == null ? 10 : Math.max(1, Math.min(MAX_LIMIT, limite));
    }

    private static void copy(JsonNode from, ObjectNode to, String... fields) {
        for (String field : fields) {
            if (from.hasNonNull(field)) {
                to.set(field, from.get(field));
            }
        }
    }

    private static ObjectNode slimAttributes(JsonNode attributes, int max) {
        ObjectNode slim = JsonNodeFactory.instance.objectNode();
        for (JsonNode attribute : attributes) {
            if (slim.size() >= max) {
                break;
            }
            String name = attribute.path("name").asString("");
            String value = attribute.path("value_name").asString("");
            if (!name.isBlank() && !value.isBlank()) {
                slim.put(name, value);
            }
        }
        return slim;
    }

    private static ObjectNode slimOffer(JsonNode offer) {
        ObjectNode slim = JsonNodeFactory.instance.objectNode();
        copy(offer, slim, "item_id", "seller_id", "price", "original_price", "currency_id", "condition",
                "official_store_id", "warranty");
        if (offer.path("shipping").has("free_shipping")) {
            slim.set("frete_gratis", offer.path("shipping").get("free_shipping"));
        }
        return slim;
    }
}
