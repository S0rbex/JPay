package ukma.jpay.analysis.domain;

import java.math.BigDecimal;

/**
 * What the model read from an image of a payment document (receipt, invoice, payment confirmation, statement).
 * {@code ChatClient...entity(PaymentDocumentAnalysis.class)} maps the model's JSON answer straight into it; the
 * same shape is stored in the analysis history as JSON.
 *
 * @param documentType    what kind of document the image shows
 * @param merchantName    the business that took the payment, or {@code null} when not visible
 * @param totalAmount     the total paid, or {@code null} when not visible
 * @param currency        ISO 4217 code of {@code totalAmount}, or {@code null}
 * @param transactionDate date (and time, when shown) of the payment in ISO-8601, or {@code null}
 * @param paymentMethod   how it was paid, at most the last four digits of a card or account, or {@code null}
 * @param summary         one or two sentences for the support person reading the history
 * @param confidence      0..1, how readable and complete the document is
 */
public record PaymentDocumentAnalysis(
        DocumentType documentType,
        String merchantName,
        BigDecimal totalAmount,
        String currency,
        String transactionDate,
        String paymentMethod,
        String summary,
        double confidence) {

    public enum DocumentType {
        RECEIPT,
        INVOICE,
        PAYMENT_CONFIRMATION,
        BANK_STATEMENT,
        OTHER,
        /** Used only by the fallback: the model gave no usable answer. */
        UNKNOWN
    }

    /**
     * Stored instead of a model answer when the model fails or answers with something unusable, so the upload is
     * still recorded and a person knows to look at the document themselves.
     */
    public static PaymentDocumentAnalysis unavailable() {
        return new PaymentDocumentAnalysis(DocumentType.UNKNOWN, null, null, null, null, null,
                "Automatic analysis is unavailable for this file; review the document manually.", 0.0);
    }
}
