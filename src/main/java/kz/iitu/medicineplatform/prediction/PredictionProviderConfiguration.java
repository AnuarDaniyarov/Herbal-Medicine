package kz.iitu.medicineplatform.prediction;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PredictionProviderConfiguration {

    @Bean
    AChEBaselinePredictionProvider acheBaselinePredictionProvider(
            @Value("${app.prediction.model-path:./data/processed/ache-baseline-model.json}") String modelPath,
            kz.iitu.medicineplatform.chem.MoleculeStandardizer standardizer,
            kz.iitu.medicineplatform.chem.MoleculeFeaturizer featurizer) {
        return new AChEBaselinePredictionProvider(new ObjectMapper(), modelPath, standardizer, featurizer);
    }

    /**
     * The router is what callers inject. The baseline provider is also a
     * {@link PredictionProvider}, and is exposed as its own bean only so that startup
     * activation can ask it to load the artifact, so this one has to be primary.
     */
    @Bean
    @org.springframework.context.annotation.Primary
    PredictionProvider predictionProvider(AChEBaselinePredictionProvider baselineProvider) {
        return new RoutedPredictionProvider(baselineProvider);
    }
}
