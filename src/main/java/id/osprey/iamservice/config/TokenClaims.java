package id.osprey.iamservice.config;

/**
 * Nama klaim token yang dipakai bersama oleh penerbit dan pembaca.
 *
 * Kenapa dipusatkan: klaim "session_id" ditulis oleh lapisan infrastruktur dan
 * dibaca oleh lapisan antarmuka. Kalau kedua sisi menuliskan nama itu sendiri,
 * salah satu bisa berubah tanpa yang lain ikut, dan sesi berhenti dikenali
 * tanpa ada yang gagal saat kompilasi.
 */
public final class TokenClaims {

    public static final String SESSION_ID = "session_id";
    public static final String TENANT_ID = "tenant_id";
    public static final String TOKEN_TYPE = "token_type";
    public static final String PURPOSE = "purpose";
    public static final String PURPOSE_MFA_CHALLENGE = "mfa_challenge";

    private TokenClaims() {
    }
}
