package org.ms.promo.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * So deixa passar chamadas que tragam {@code Authorization: Bearer <token>} com o segredo
 * compartilhado com o orquestrador. O Agent Card continua publico, para a descoberta A2A.
 * <p>
 * A checagem fica na camada HTTP, e nao em um {@code TaskAuthorizationProvider} do SDK A2A,
 * porque no spring-ai-a2a 0.4.0 o provider registrado e descartado: o Spring executa o
 * {@code @PostConstruct} de CDI do {@code DefaultRequestHandler}, que zera o campo.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SharedTokenFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(SharedTokenFilter.class);

    private static final String BEARER = "Bearer ";

    private final byte[] expectedToken;

    public SharedTokenFilter(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalStateException(
                    "agent.auth.token nao configurado: defina A2A_SHARED_TOKEN com o mesmo valor do orquestrador");
        }
        this.expectedToken = token.getBytes(StandardCharsets.UTF_8);
    }

    /** O Agent Card e publico: e por ele que os clientes descobrem o agente. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return "GET".equals(request.getMethod())
                && (path.equals("/.well-known/agent-card.json") || path.equals("/card"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (hasValidToken(request.getHeader(HttpHeaders.AUTHORIZATION))) {
            chain.doFilter(request, response);
            return;
        }
        log.warn("Chamada negada (token ausente ou invalido): {} {} de {}", request.getMethod(),
                request.getRequestURI(), request.getRemoteAddr());
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"unauthorized\"}");
    }

    private boolean hasValidToken(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return false;
        }
        byte[] presented = authorization.substring(BEARER.length()).strip().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(this.expectedToken, presented); // comparacao em tempo constante
    }
}
