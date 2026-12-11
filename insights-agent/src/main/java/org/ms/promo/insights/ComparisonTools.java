package org.ms.promo.insights;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Tool local (Spring AI) do agente de analise: faz o diff das fichas tecnicas de forma
 * deterministica, para o comparativo nao depender da memoria do modelo.
 */
@Component
public class ComparisonTools {

    public record Diferenca(String produto, String concorrente) {
    }

    public record Comparativo(Map<String, Diferenca> diferentes, Map<String, String> iguais,
            Map<String, String> soNoProduto, Map<String, String> soNoConcorrente) {
    }

    @Tool(description = "Compara duas fichas tecnicas (atributo -> valor) e separa o que e diferente, "
            + "o que e igual e o que so existe em um dos produtos.")
    public Comparativo compararFichasTecnicas(
            @ToolParam(description = "Ficha tecnica do produto analisado") Map<String, String> produto,
            @ToolParam(description = "Ficha tecnica do concorrente") Map<String, String> concorrente) {
        Map<String, String> a = normalize(produto);
        Map<String, String> b = normalize(concorrente);

        Map<String, Diferenca> diferentes = new LinkedHashMap<>();
        Map<String, String> iguais = new LinkedHashMap<>();
        Map<String, String> soNoProduto = new LinkedHashMap<>();
        Map<String, String> soNoConcorrente = new LinkedHashMap<>();

        a.forEach((atributo, valor) -> {
            String outro = b.get(atributo);
            if (outro == null) {
                soNoProduto.put(atributo, valor);
            }
            else if (outro.equalsIgnoreCase(valor)) {
                iguais.put(atributo, valor);
            }
            else {
                diferentes.put(atributo, new Diferenca(valor, outro));
            }
        });
        b.forEach((atributo, valor) -> {
            if (!a.containsKey(atributo)) {
                soNoConcorrente.put(atributo, valor);
            }
        });
        return new Comparativo(diferentes, iguais, soNoProduto, soNoConcorrente);
    }

    /** Chaves sem diferenca de caixa/espacos, para "Marca" casar com "marca ". */
    private static Map<String, String> normalize(Map<String, String> ficha) {
        Map<String, String> normalized = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (ficha != null) {
            ficha.forEach((atributo, valor) -> {
                if (atributo != null && valor != null) {
                    normalized.put(atributo.strip(), valor.strip());
                }
            });
        }
        return normalized;
    }
}
