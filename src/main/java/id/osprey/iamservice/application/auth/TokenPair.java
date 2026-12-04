package id.osprey.iamservice.application.auth;

import java.util.List;

/**
 * Hasil login yang siap dikirim ke pemanggil.
 *
 * Normal path: accessToken + refreshToken diisi.
 * MFA challenge path: accessToken/refreshToken null, mfaRequired=true,
 * challengeToken diisi (JWT 5 menit); selesaikan via MFA verify.
 *
 * @param accessToken   token untuk header Authorization (null saat challenge)
 * @param refreshToken  token penukar (null saat challenge)
 * @param expiresIn     sisa masa berlaku token akses dalam detik
 * @param roles         role pengguna
 * @param mfaRequired   apakah tantangan MFA harus diselesaikan
 * @param challengeToken token tantangan (hanya saat mfaRequired=true)
 */
public record TokenPair(String accessToken,
                        String refreshToken,
                        long expiresIn,
                        List<String> roles,
                        boolean mfaRequired,
                        String challengeToken) {

    public TokenPair {
        roles = roles == null ? List.of() : List.copyOf(roles);
    }

    /** Normal login result (no MFA challenge). */
    public static TokenPair of(String accessToken, String refreshToken,
                               long expiresIn, List<String> roles) {
        return new TokenPair(accessToken, refreshToken, expiresIn, roles, false, null);
    }

    /** MFA challenge result: caller must call MFA verify to obtain tokens. */
    public static TokenPair mfaChallenge(String challengeToken) {
        return new TokenPair(null, null, 0, List.of(), true, challengeToken);
    }
}
