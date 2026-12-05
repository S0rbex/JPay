package ukma.jpay.analysis.error;

import ukma.jpay.common.error.BusinessException;
import ukma.jpay.common.error.ProblemType;

import java.util.Map;
import java.util.UUID;

public class AnalysisNotFoundException extends BusinessException {

    private final UUID analysisId;

    public AnalysisNotFoundException(UUID analysisId) {
        super(ProblemType.ANALYSIS_NOT_FOUND, "Analysis not found: " + analysisId);
        this.analysisId = analysisId;
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("analysisId", analysisId.toString());
    }
}
