package kz.iitu.medicineplatform.prediction;

public class RoutedPredictionProvider implements PredictionProvider {
    private final AChEBaselinePredictionProvider baselineProvider;

    public RoutedPredictionProvider(AChEBaselinePredictionProvider baselineProvider) {
        this.baselineProvider = baselineProvider;
    }

    @Override
    public PredictionResult evaluate(String smiles, String activityCode, ModelVersion modelVersion) {
        if (!"ML_BASELINE".equalsIgnoreCase(modelVersion.getExecutionType())) {
            throw new UnsupportedPredictionActivityException();
        }
        return baselineProvider.evaluate(smiles, activityCode, modelVersion);
    }
}
