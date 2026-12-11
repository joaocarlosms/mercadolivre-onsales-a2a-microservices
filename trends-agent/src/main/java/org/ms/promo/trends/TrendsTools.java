package org.ms.promo.trends;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.Locale;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

/**
 * Tool local (Spring AI) do agente de tendencias: o modelo nao sabe que dia e hoje, e a
 * sazonalidade explica boa parte do que esta em alta.
 */
@Component
public class TrendsTools {

    private static final Locale PT_BR = Locale.of("pt", "BR");

    public record DataAtual(String data, String diaDaSemana, String mes, int ano) {
    }

    @Tool(description = "Retorna a data de hoje no Brasil (fuso de Sao Paulo), para analisar sazonalidade.")
    public DataAtual dataAtual() {
        LocalDate hoje = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        return new DataAtual(hoje.toString(), hoje.getDayOfWeek().getDisplayName(TextStyle.FULL, PT_BR),
                hoje.getMonth().getDisplayName(TextStyle.FULL, PT_BR), hoje.getYear());
    }
}
