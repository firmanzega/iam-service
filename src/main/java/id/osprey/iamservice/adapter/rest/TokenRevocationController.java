package id.osprey.iamservice.adapter.rest;

import id.osprey.iamservice.adapter.rest.dto.TokenRevokeResponse;
import id.osprey.iamservice.domain.auth.RevokedAccessTokenRepository;
import id.osprey.iamservice.domain.auth.TokenRevocationService;
import id.osprey.iamservice.domain.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST controller for access token revocation (ADR-0031).
 *
 * Endpoints allow instant revocation of access tokens without waiting for
 * their 15-minute TTL to expire.
 */
@Tag(name = "Token revoke", description = "Access token revocation (instant revocation for incident response)")
@RestController
@RequestMapping("/v1/auth")
public class TokenRevocationController {

    private final RevokedAccessTokenRepository revocationRepository;
    private final TokenRevocationService revocationService;

    public TokenRevocationController(RevokedAccessTokenRepository revocationRepository,
                                     TokenRevocationService revocationService) {
        this.revocationRepository = revocationRepository;
        this.revocationService = revocationService;
    }

    /**
     * Revokes the caller's own access token. The `jti` of the token carried
     * in the Authorization header is added to the blocklist.
     */
    @Operation(summary = "Revoke own access token",
            description = "Adds the current access token's jti to the blocklist for instant revocation.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Access token revoked"),
            @ApiResponse(responseCode = "401", description = "Not authenticated")
    })
    @SecurityRequirement(name = "bearerAuth")
    @DeleteMapping("/tokens/revoke")
    public ResponseEntity<TokenRevokeResponse> revokeOwn(
            @AuthenticationPrincipal Jwt jwt) {
        String jti = jwt.getId(); // JWT "jti" claim
        if (jti == null || jti.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new TokenRevokeResponse(false));
        }

        Long userId = WebMapper.actorId(jwt);
        Long tenantId = TenantContext.getTenantId();

        // Find or create revocation entry
        var existing = revocationRepository.findByJti(jti);
        if (existing.isEmpty()) {
            var entry = new id.osprey.iamservice.domain.auth.RevokedAccessToken(
                    jti, userId, tenantId,
                    jwt.getExpiresAt(), jwt.getIssuedAt());
            revocationRepository.save(entry);
        }

        return ResponseEntity.status(HttpStatus.NO_CONTENT)
                .body(new TokenRevokeResponse(true));
    }

    /**
     * Revokes ALL access tokens of a user (ADMIN only). Forces the user to
     * log in again. Tenant-scoped: target user must belong to caller's tenant.
     */
    @Operation(summary = "Revoke all access tokens of a user (ADMIN)",
            description = "ADMIN only. Marks all access tokens of the target user as revoked.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "All tokens revoked"),
            @ApiResponse(responseCode = "401", description = "Not authenticated"),
            @ApiResponse(responseCode = "403", description = "Role not sufficient (requires ADMIN)"),
            @ApiResponse(responseCode = "404", description = "User not found in this tenant")
    })
    @SecurityRequirement(name = "bearerAuth")
    @DeleteMapping("/admin/users/{id}/tokens/revoke")
    public ResponseEntity<Void> revokeAllForUser(
            @Parameter(description = "Target user id")
            @PathVariable Long id) {
        revocationService.revokeAllTokens(id);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    // Avoid unused import warning
    private static final UUID UNUSED = UUID.fromString("00000000-0000-0000-0000-000000000000");
}
