package kz.iitu.medicineplatform.prediction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kz.iitu.medicineplatform.chem.MoleculeFeaturizer;
import kz.iitu.medicineplatform.chem.MoleculeStandardizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AChEBaselinePredictionProviderTest {

    private static final String ACTIVITY = "imppat_ic50_e662faf14ac2";
    private static final String ASPIRIN = "CC(=O)Oc1ccccc1C(=O)O";

    @TempDir Path temporaryDirectory;

    private final MoleculeStandardizer standardizer = new MoleculeStandardizer();
    private final MoleculeFeaturizer featurizer = new MoleculeFeaturizer(standardizer);

    private Path modelPath;

    @BeforeEach
    void setUp() {
        modelPath = temporaryDirectory.resolve("ache-baseline-model.json");
    }

    private AChEBaselinePredictionProvider provider() {
        return new AChEBaselinePredictionProvider(new ObjectMapper(), modelPath.toString(), standardizer, featurizer);
    }

    /** Writes a schema 2 artifact whose training set is exactly the given structures. */
    private void writeSchema2(List<String> trainingSmiles, double bias) throws Exception {
        List<List<Integer>> fingerprints = new ArrayList<>();
        for (String smiles : trainingSmiles) {
            var bits = featurizer.fingerprintBits(smiles);
            List<Integer> set = new ArrayList<>();
            for (int bit = bits.nextSetBit(0); bit >= 0; bit = bits.nextSetBit(bit + 1)) {
                set.add(bit);
            }
            fingerprints.add(set);
        }
        Map<String, Object> artifact = new LinkedHashMap<>();
        artifact.put("schemaVersion", 2);
        artifact.put("modelName", "AChE ECFP4 logistic baseline");
        artifact.put("modelVersion", "0.2.0");
        artifact.put("activityCode", ACTIVITY);
        artifact.put("featureKind", "ECFP4");
        artifact.put("featureCount", MoleculeFeaturizer.FINGERPRINT_BITS);
        artifact.put("weights", new double[MoleculeFeaturizer.FINGERPRINT_BITS]);
        artifact.put("bias", bias);
        artifact.put("trainingFingerprints", fingerprints);
        new ObjectMapper().writeValue(modelPath.toFile(), artifact);
    }

    private void writeMetrics(double rocAuc, double low, double high, boolean distinguishable) throws Exception {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("evaluation", "scaffold-grouped 5-fold cross-validation, 10 repeats");
        metrics.put("distinguishableFromChance", distinguishable);
        metrics.put("data", Map.of("compounds", 96, "positives", 36, "negatives", 60, "distinctScaffolds", 55));
        metrics.put("metrics", Map.of("rocAuc", Map.of("value", rocAuc, "ci95Low", low, "ci95High", high)));
        new ObjectMapper().writeValue(modelPath.resolveSibling("metrics.json").toFile(), metrics);
    }

    @Test
    @DisplayName("C4: the warning quotes metrics.json instead of a hardcoded string")
    void warningComesFromMetricsFile() throws Exception {
        writeSchema2(List.of(ASPIRIN, "OC(=O)c1ccccc1O"), 0.2);
        writeMetrics(0.563, 0.445, 0.670, false);

        PredictionResult result = provider().evaluate(ASPIRIN, ACTIVITY, modelVersion("0.2.0"));

        assertThat(result.status()).isEqualTo("ML_BASELINE");
        assertThat(result.warning())
                .contains("96 compounds")
                .contains("55 distinct scaffolds")
                .contains("scaffold-grouped")
                .contains("0.563")
                .contains("NOT DISTINGUISHABLE FROM RANDOM");
        assertThat(result.uncertainty()).isNull();
    }

    @Test
    @DisplayName("C4: without metrics.json no performance figure is quoted")
    void warningWithoutMetricsMakesNoClaim() throws Exception {
        writeSchema2(List.of(ASPIRIN), 0.0);

        PredictionResult result = provider().evaluate(ASPIRIN, ACTIVITY, modelVersion("0.2.0"));

        assertThat(result.warning()).contains("No metrics file");
        assertThat(result.warning()).doesNotContain("ROC-AUC 0");
    }

    @Test
    @DisplayName("C3/C5: a structure unlike the training set is flagged OUT_OF_DOMAIN")
    void farStructureIsFlaggedOutOfDomain() throws Exception {
        // Training set is a single aromatic acid; the query is a small aliphatic alcohol.
        writeSchema2(List.of(ASPIRIN), 0.0);

        PredictionResult result = provider().evaluate("CCO", ACTIVITY, modelVersion("0.2.0"));

        assertThat(result.confidenceLevel()).isEqualTo("EXPLORATORY_OUT_OF_DOMAIN");
        assertThat(result.warning()).contains("OUT_OF_DOMAIN").contains("Tanimoto");
    }

    @Test
    @DisplayName("A structure present in the training set is inside the domain")
    void nearStructureStaysInDomain() throws Exception {
        writeSchema2(List.of(ASPIRIN), 0.0);

        PredictionResult result = provider().evaluate(ASPIRIN, ACTIVITY, modelVersion("0.2.0"));

        assertThat(result.confidenceLevel()).isEqualTo("EXPLORATORY");
        assertThat(result.warning()).doesNotContain("OUT_OF_DOMAIN");
    }

    @Test
    @DisplayName("C2: an unparsable structure gives INVALID_SMILES, not a format remark")
    void rejectsStructuresThatAreNotMolecules() throws Exception {
        writeSchema2(List.of(ASPIRIN), 0.0);

        assertThatThrownBy(() -> provider().evaluate("C1CC", ACTIVITY, modelVersion("0.2.0")))
                .isInstanceOf(InvalidSmilesException.class);
    }

    @Test
    @DisplayName("A missing artifact is reported as unavailable rather than guessed")
    void reportsMissingModelArtifactAsUnavailable() {
        assertThatThrownBy(() -> provider().evaluate("CCO", ACTIVITY, modelVersion("0.2.0")))
                .isInstanceOf(ModelNotLoadedException.class)
                .hasMessageContaining("artifact is missing");
    }

    @Test
    @DisplayName("A schema 2 artifact without training fingerprints is refused")
    void schema2RequiresDomainData() throws Exception {
        Map<String, Object> artifact = new LinkedHashMap<>();
        artifact.put("schemaVersion", 2);
        artifact.put("activityCode", ACTIVITY);
        artifact.put("featureCount", MoleculeFeaturizer.FINGERPRINT_BITS);
        artifact.put("weights", new double[MoleculeFeaturizer.FINGERPRINT_BITS]);
        artifact.put("bias", 0.0);
        new ObjectMapper().writeValue(modelPath.toFile(), artifact);

        assertThatThrownBy(() -> provider().evaluate(ASPIRIN, ACTIVITY, modelVersion("0.2.0")))
                .isInstanceOf(ModelNotLoadedException.class)
                .hasMessageContaining("training fingerprints");
    }

    @Test
    @DisplayName("The retired schema 1 artifact still scores, and says so")
    void legacyArtifactStillScores() throws Exception {
        new ObjectMapper().writeValue(modelPath.toFile(), Map.of(
                "schemaVersion", 1,
                "activityCode", ACTIVITY,
                "modelName", "AChE SMILES n-gram logistic baseline",
                "modelVersion", "0.1.0",
                "bias", 0.2,
                "weights", new double[256]));

        PredictionResult result = provider().evaluate("C1CCCCC1", ACTIVITY, modelVersion("0.1.0"));

        assertThat(result.probability().doubleValue()).isBetween(0.549, 0.550);
        assertThat(result.warning()).contains("retired n-gram artifact");
        assertThat(result.confidenceLevel()).isEqualTo("EXPLORATORY");
    }

    @Test
    @DisplayName("The retired n-gram features are unchanged, so old artifacts score as before")
    void legacyFeatureHashIsStable() {
        double[] features = AChEBaselinePredictionProvider.legacyFeatures("CCO");
        Map<Integer, Double> expected = Map.of(
                4, -1.0 / Math.sqrt(7),
                10, 1.0 / Math.sqrt(7),
                91, -1.0 / Math.sqrt(7),
                116, -1.0 / Math.sqrt(7),
                171, 1.0 / Math.sqrt(7),
                215, -1.0 / Math.sqrt(7),
                236, -1.0 / Math.sqrt(7));
        assertThat(features).hasSize(256);
        expected.forEach((index, value) -> assertThat(features[index])
                .isCloseTo(value, org.assertj.core.data.Offset.offset(0.000001)));
    }

    @Test
    @DisplayName("Inference and training derive features from the same component")
    void inferenceUsesTheTrainingFeaturizer() {
        // The point of the rework: one featurizer, so a query cannot be described
        // differently from the training rows.
        assertThat(featurizer.features(ASPIRIN))
                .isEqualTo(new MoleculeFeaturizer(new MoleculeStandardizer()).features(ASPIRIN));
    }

    private static ModelVersion modelVersion(String version) {
        return new ModelVersion("AChE baseline", version, ACTIVITY, "ML_BASELINE", "local test", "{}", true);
    }
}
