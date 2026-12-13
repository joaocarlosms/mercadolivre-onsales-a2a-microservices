package org.ms.promo.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "mercadolivre")
public record MercadoLivreProperties(String apiBaseUrl, String siteId, String accessToken, boolean mock) {

    public boolean hasToken() {
        return accessToken != null && !accessToken.isBlank();
    }
}
