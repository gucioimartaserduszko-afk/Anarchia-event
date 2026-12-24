package pl.boatspeed;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Set;

/**
 * Czysta logika licencji (bez klas Minecrafta): podpis Ed25519 + przypisanie do jednego konta + data ważności.
 * Kod = base64url(dane) + "." + base64url(podpis), dane = "v1|uuid|nick|dzień_wygaśnięcia|id".
 */
public final class LicenseCore {
    public static final class Result {
        public final boolean ok;
        public final String reason, nick, id;
        public final long expiryDay;

        Result(boolean ok, String reason, String nick, String id, long expiryDay) {
            this.ok = ok;
            this.reason = reason;
            this.nick = nick;
            this.id = id;
            this.expiryDay = expiryDay;
        }
    }

    private static Result fail(String reason) {
        return new Result(false, reason, "", "", 0);
    }

    public static String normUuid(String u) {
        return u == null ? "" : u.replace("-", "").trim().toLowerCase();
    }

    /** @param todayDay dzień (UTC) jako liczba dni od 1970-01-01, 0 w kodzie = bez limitu czasu */
    public static Result check(String code, String publicKeyB64, String accountUuid, long todayDay, Set<String> revoked) {
        try {
            if (code == null || code.isBlank()) return fail("brak kodu licencji");
            String c = code.trim().replaceAll("\\s+", "");
            int dot = c.indexOf('.');
            if (dot <= 0 || dot == c.length() - 1) return fail("niepoprawny format kodu");
            byte[] payload = Base64.getUrlDecoder().decode(c.substring(0, dot));
            byte[] sig = Base64.getUrlDecoder().decode(c.substring(dot + 1));
            PublicKey pk = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyB64.trim())));
            Signature s = Signature.getInstance("Ed25519");
            s.initVerify(pk);
            s.update(payload);
            if (!s.verify(sig)) return fail("kod nieprawidłowy (zły podpis)");
            String[] f = new String(payload, StandardCharsets.UTF_8).split("\\|", -1);
            if (f.length != 5 || !f[0].equals("v1")) return fail("nieobsługiwana wersja licencji");
            String uuid = normUuid(f[1]);
            long exp = Long.parseLong(f[3]);
            if (accountUuid == null || accountUuid.isEmpty()) return fail("brak ID konta");
            if (!uuid.equals(normUuid(accountUuid))) return fail("licencja jest przypisana do innego konta");
            if (exp != 0 && todayDay > exp) return fail("licencja wygasła");
            if (revoked != null && revoked.contains(f[4].toLowerCase())) return fail("licencja została unieważniona");
            return new Result(true, "", f[2], f[4], exp);
        } catch (Exception e) {
            return fail("kod nieprawidłowy");
        }
    }
}
