package ukma.jpay.analysis.domain;

public enum AnalysisStatus {
    /** The model answered and its answer was mapped into {@link PaymentDocumentAnalysis}. */
    ANALYZED,
    /** The model failed or answered with something unusable; {@link PaymentDocumentAnalysis#unavailable()} was stored. */
    FALLBACK
}
