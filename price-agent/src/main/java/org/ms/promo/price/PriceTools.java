package org.ms.promo.price;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Tools locais (Spring AI) do agente de precos: aritmetica e ordenacao deterministicas,
 * para o modelo nao fazer conta "de cabeca".
 */
@Component
public class PriceTools {

    public record Desconto(BigDecimal precoOriginal, BigDecimal precoAtual, BigDecimal economia,
            BigDecimal percentual) {
    }

    public record Oferta(String nome, BigDecimal preco) {
    }

    @Tool(description = "Calcula a economia em reais e o desconto percentual entre o preco original e o preco atual.")
    public Desconto calcularDesconto(@ToolParam(description = "Preco original (de), em reais") BigDecimal precoOriginal,
            @ToolParam(description = "Preco atual (por), em reais") BigDecimal precoAtual) {
        if (precoOriginal == null || precoAtual == null || precoOriginal.signum() <= 0) {
            throw new IllegalArgumentException("precoOriginal deve ser maior que zero e precoAtual e obrigatorio");
        }
        BigDecimal economia = precoOriginal.subtract(precoAtual);
        BigDecimal percentual = economia.multiply(BigDecimal.valueOf(100))
            .divide(precoOriginal, 1, RoundingMode.HALF_UP);
        return new Desconto(precoOriginal, precoAtual, economia.setScale(2, RoundingMode.HALF_UP), percentual);
    }

    @Tool(description = "Ordena uma lista de ofertas do menor para o maior preco.")
    public List<Oferta> ranquearPorPreco(@ToolParam(description = "Ofertas com nome e preco em reais") List<Oferta> ofertas) {
        return ofertas.stream()
            .filter(oferta -> oferta.preco() != null)
            .sorted(Comparator.comparing(Oferta::preco))
            .toList();
    }
}
