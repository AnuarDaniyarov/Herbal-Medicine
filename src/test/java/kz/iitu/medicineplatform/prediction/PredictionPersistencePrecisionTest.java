package kz.iitu.medicineplatform.prediction;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PredictionPersistencePrecisionTest {
    @Test
    void responseValuesUseTheSamePrecisionAsPredictionColumns() {
        ModelVersion version = new ModelVersion("AChE baseline", "0.1.0",
                "imppat_ic50_e662faf14ac2", "ML_BASELINE", "test", "{}", true);
        Prediction prediction = new Prediction(null, "CCO", version.getActivityCode(), version, "warning", "ML_BASELINE");
        prediction.setResult(new PredictionResult("ACTIVE", new BigDecimal("1.123456789"),
                new BigDecimal("0.123456789"), new BigDecimal("0.123456789"),
                "EXPLORATORY", "ML_BASELINE", "warning"));

        assertThat(prediction.getPredictedValue()).isEqualByComparingTo("1.12345679");
        assertThat(prediction.getProbability()).isEqualByComparingTo("0.1234568");
        assertThat(prediction.getUncertainty()).isEqualByComparingTo("0.12345679");
    }
}
