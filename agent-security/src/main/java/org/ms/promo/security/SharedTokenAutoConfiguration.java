package org.ms.promo.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Registra o filtro de token compartilhado em todo agente que tiver este modulo no
 * classpath. O agente nao sobe sem {@code agent.auth.token} (falha fechada).
 */
@AutoConfiguration
public class SharedTokenAutoConfiguration {

    @Bean
    SharedTokenFilter sharedTokenFilter(@Value("${agent.auth.token:}") String token) {
        return new SharedTokenFilter(token);
    }
}
