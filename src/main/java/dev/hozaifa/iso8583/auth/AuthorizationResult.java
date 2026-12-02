package dev.hozaifa.iso8583.auth;

/**
 * What the issuer decided: the response code that goes back in DE 39, the approval code
 * in DE 38 when there is one, and the amount the decision was made against.
 *
 * <p>The amount is carried so a later copy of the same transaction can be checked
 * against it rather than silently authorised a second time.
 */
public record AuthorizationResult(String responseCode, String authCode, long amountMinorUnits) {

    /** DE 39 "00" — approved. */
    public static final String APPROVED = "00";
    /** DE 39 "05" — do not honour. */
    public static final String DECLINED = "05";
    /** DE 39 "12" — invalid transaction. */
    public static final String INVALID = "12";
    /** DE 39 "91" — issuer or link unavailable; the acquirer should retry or reverse. */
    public static final String UNAVAILABLE = "91";

    public static AuthorizationResult approved(String authCode, long amountMinorUnits) {
        return new AuthorizationResult(APPROVED, authCode, amountMinorUnits);
    }

    public static AuthorizationResult declined(String responseCode, long amountMinorUnits) {
        return new AuthorizationResult(responseCode, null, amountMinorUnits);
    }

    public boolean isApproved() {
        return APPROVED.equals(responseCode);
    }

    @Override
    public String toString() {
        return "DE39=%s%s amount=%d".formatted(
                responseCode, authCode == null ? "" : " DE38=" + authCode, amountMinorUnits);
    }
}
