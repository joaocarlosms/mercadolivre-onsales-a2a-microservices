package org.ms.promo.mcp;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.core.io.ClassPathResource;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * Catalogo ficticio para testes locais sem ML_ACCESS_TOKEN (mercadolivre.mock=true).
 * Responde aos mesmos caminhos da API do Mercado Livre, no mesmo formato bruto, a partir
 * de mock/catalog.json, de modo que as tools continuam exercitando o codigo real.
 */
class MockCatalog {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private static final Set<String> STOPWORDS = Set.of("com", "sem", "para", "por", "que", "mais", "uma", "dos",
            "das", "melhor", "melhores", "oferta", "ofertas", "promocao", "promocoes", "barato", "barata");

    private final JsonNode data;

    MockCatalog() {
        try (InputStream in = new ClassPathResource("mock/catalog.json").getInputStream()) {
            this.data = JsonMapper.builder().build().readTree(in);
        }
        catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    JsonNode respond(URI uri) {
        String[] path = uri.getPath().replaceFirst("^/", "").split("/");
        var query = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        String q = decode(query.getFirst("q"));
        int limit = parseLimit(query.getFirst("limit"));

        if (path.length == 4 && path[0].equals("sites") && path[2].equals("domain_discovery")) {
            return discoverCategories(q, limit);
        }
        if (path.length == 2 && path[0].equals("products") && path[1].equals("search")) {
            return searchProducts(q, limit);
        }
        if (path.length == 2 && path[0].equals("products")) {
            return productDetail(path[1]);
        }
        if (path.length == 3 && path[0].equals("products") && path[2].equals("items")) {
            return productItems(path[1], limit);
        }
        if (path[0].equals("trends") && (path.length == 2 || path.length == 3)) {
            return path.length == 2 ? this.data.path("general_trends") : category(path[2]).path("trends");
        }
        if (path.length == 4 && path[0].equals("highlights")) {
            return bestSellers(path[3]);
        }
        return notFound("caminho " + uri.getPath());
    }

    private JsonNode discoverCategories(String q, int limit) {
        ArrayNode result = JSON.arrayNode();
        for (JsonNode category : this.data.path("categories")) {
            if (result.size() < limit && score(q, searchText(category)) > 0) {
                ObjectNode node = result.addObject();
                for (String field : List.of("domain_id", "domain_name", "category_id", "category_name")) {
                    node.set(field, category.get(field));
                }
            }
        }
        return result;
    }

    private JsonNode searchProducts(String q, int limit) {
        record Hit(JsonNode product, int score) {
        }
        List<Hit> hits = new ArrayList<>();
        for (JsonNode product : this.data.path("products")) {
            String text = product.path("name").asString("") + " "
                    + searchText(category(product.path("category_id").asString("")));
            int score = score(q, text);
            if (score > 0) {
                hits.add(new Hit(product, score));
            }
        }
        hits.sort(Comparator.comparingInt(Hit::score).reversed());
        ObjectNode body = JSON.objectNode();
        ArrayNode results = body.putArray("results");
        hits.stream().limit(limit).forEach(hit -> results.add(withoutItems(hit.product())));
        return body;
    }

    private JsonNode productDetail(String id) {
        JsonNode product = product(id);
        if (product == null) {
            return notFound("produto " + id);
        }
        ObjectNode detail = withoutItems(product);
        // os anuncios do catalogo ficticio estao ordenados do menor para o maior preco
        detail.set("buy_box_winner", product.path("items").path(0));
        return detail;
    }

    private JsonNode productItems(String id, int limit) {
        JsonNode product = product(id);
        if (product == null) {
            return notFound("produto " + id);
        }
        ObjectNode body = JSON.objectNode();
        ArrayNode results = body.putArray("results");
        for (JsonNode item : product.path("items")) {
            if (results.size() < limit) {
                results.add(item);
            }
        }
        return body;
    }

    private JsonNode bestSellers(String categoryId) {
        ObjectNode body = JSON.objectNode();
        ArrayNode content = body.putArray("content");
        int position = 1;
        for (JsonNode id : category(categoryId).path("best_sellers")) {
            ObjectNode entry = content.addObject();
            entry.set("id", id);
            entry.put("position", position++);
            entry.put("type", "PRODUCT");
        }
        return body;
    }

    private JsonNode category(String categoryId) {
        for (JsonNode category : this.data.path("categories")) {
            if (category.path("category_id").asString("").equalsIgnoreCase(categoryId)) {
                return category;
            }
        }
        return JSON.missingNode();
    }

    private JsonNode product(String id) {
        for (JsonNode product : this.data.path("products")) {
            if (product.path("id").asString("").equalsIgnoreCase(id)) {
                return product;
            }
        }
        return null;
    }

    private static ObjectNode withoutItems(JsonNode product) {
        ObjectNode copy = (ObjectNode) product.deepCopy();
        copy.remove("items");
        return copy;
    }

    private static String searchText(JsonNode category) {
        StringBuilder text = new StringBuilder(category.path("category_name").asString(""));
        category.path("keywords").forEach(keyword -> text.append(' ').append(keyword.asString("")));
        return text.toString();
    }

    /** Quantos termos da busca aparecem no texto (sem acentos, ignorando plural simples). */
    private static int score(String q, String text) {
        // espaco na frente de cada palavra: o termo precisa casar com o inicio de uma palavra
        String haystack = " " + normalize(text).replaceAll("[^a-z0-9]+", " ");
        int score = 0;
        for (String token : normalize(q).split("[^a-z0-9]+")) {
            if (token.length() < 3 || STOPWORDS.contains(token)) {
                continue;
            }
            String stem = token.length() > 4 && token.endsWith("es") ? token.substring(0, token.length() - 2)
                    : token.length() > 3 && token.endsWith("s") ? token.substring(0, token.length() - 1) : token;
            if (haystack.contains(" " + stem)) {
                score++;
            }
        }
        return score;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT);
    }

    private static String decode(String value) {
        return value == null ? "" : UriUtils.decode(value, StandardCharsets.UTF_8);
    }

    private static int parseLimit(String value) {
        try {
            return value == null ? 20 : Integer.parseInt(value);
        }
        catch (NumberFormatException ex) {
            return 20;
        }
    }

    private static ObjectNode notFound(String what) {
        ObjectNode node = JSON.objectNode();
        node.put("erro", "Nao encontrado no catalogo ficticio (ML_MOCK=true): " + what);
        return node;
    }
}
