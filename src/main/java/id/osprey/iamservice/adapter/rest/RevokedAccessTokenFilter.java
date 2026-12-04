package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.domain.auth.RevokedAccessTokenRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Filter that checks the JWT `jti` claim against the access token blocklist
 * (ADR-0031) BEFORE Bearer token validation.
 *
 * If the `jti` is found in revoked_access_tokens, the request is rejected
 * with 401 token_revoked. This enables instant revocation of access tokens
 * without waiting for their 15-minute TTL to expire.
 *
 * The `jti` is read from the JWT payload without signature verification
 * (it is not a secret); the signature is still verified downstream by the
 * BearerTokenAuthenticationFilter.
 *
 * This filter runs BEFORE BearerTokenAuthenticationFilter so revoked tokens
 * are rejected early.
 */
@Component
public class RevokedAccessTokenFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RevokedAccessTokenFilter.class);

    private final RevokedAccessTokenRepository revocationRepository;
    private final ObjectMapper objectMapper;

    public RevokedAccessTokenFilter(RevokedAccessTokenRepository revocationRepository,
                                    ObjectMapper objectMapper) {
        this.revocationRepository = revocationRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7).trim();
            String jti = extractJti(token);
            Long userId = extractUserId(token);
            boolean revoked = false;
            if (jti != null && revocationRepository.findByJti(jti).isPresent()) {
                revoked = true;
                log.warn("Revoked access token used (jti={}) on {}", jti, request.getRequestURI());
            }
            if (!revoked && userId != null) {
                String allJti = "all:user:" + userId;
                if (revocationRepository.findByJti(allJti).isPresent()) {
                    revoked = true;
                    log.warn("All tokens revoked for user (userId={}) on {}", userId, request.getRequestURI());
                }
            }
            if (revoked) {
                writeTokenRevoked(request, response);
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Extracts the `jti` claim from a JWT payload without verifying the
     * signature. JWT format: header.payload.signature (base64url).
     *
     * @return the jti value, or null if not present or token is malformed
     */
    private String extractJti(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) {
                return null;
            }
            String payload = base64UrlDecode(parts[1]);
            // Simple JSON scan for "jti"
            int idx = payload.indexOf("\"jti\"");
            if (idx < 0) {
                return null;
            }
            int colon = payload.indexOf(':', idx);
            if (colon < 0) {
                return null;
            }
            int start = payload.indexOf('"', colon + 1);
            if (start < 0) {
                return null;
            }
            int end = payload.indexOf('"', start + 1);
            if (end < 0) {
                return null;
            }
            return payload.substring(start + 1, end);
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * Extracts the `user_id` claim (subject `sub`) from a JWT payload without
     * verifying the signature.
     */
    private Long extractUserId(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) {
                return null;
            }
            String payload = base64UrlDecode(parts[1]);
            int idx = payload.indexOf("\"sub\"");
            if (idx < 0) {
                return null;
            }
            int colon = payload.indexOf(':', idx);
            if (colon < 0) {
                return null;
            }
            int start = payload.indexOf('"', colon + 1);
            if (start < 0) {
                return null;
            }
            int end = payload.indexOf('"', start + 1);
            if (end < 0) {
                return null;
            }
            String sub = payload.substring(start + 1, end);
            return Long.valueOf(sub);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String base64UrlDecode(String input) {
        // Add padding
        String s = input;
        while (s.length() % 4 != 0) {
            s += '=';
        }
        s = s.replace('-', '+').replace('_', '/');
        byte[] decoded = Base64.getDecoder().decode(s);
        return new String(decoded, StandardCharsets.UTF_8);
    }

    private void writeTokenRevoked(HttpServletRequest request, HttpServletResponse response)
            throws IOException {

        ErrorResponse body = ErrorResponse.of(
                HttpStatus.UNAUTHORIZED,
                "token_revoked",
                request.getRequestURI(),
                null);

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType("application/json");
        objectMapper.writeValue(response.getWriter(), body);
    }
}
