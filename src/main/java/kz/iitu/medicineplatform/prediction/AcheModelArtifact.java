package kz.iitu.medicineplatform.prediction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;

/**
 * The trained AChE artifact, loaded from disk and validated.
 *
 * <p>Schema 2 is produced by {@code TrainAcheBaseline}: ECFP4 weights plus the
 * fingerprints of the training set, which is what lets inference tell whether a query
 * resembles anything the model has seen. Schema 1 is the retired hashed-n-gram model,
 * still readable so an existing deployment keeps answering until it is retrained.
 */
public record AcheModelArtifact(int schemaVersion, String modelName, String modelVersion, String activityCode,
                                double[] weights, double bias, List<BitSet> trainingFingerprints,
                                JsonNode metrics) {

    public static final String ACTIVITY_CODE = "imppat_ic50_e662faf14ac2";
    private static final int LEGACY_FEATURE_COUNT = 256;

    public boolean legacyNgramModel() {
        return schemaVersion == 1;
    }

    /** Reads and validates the artifact, and the sibling metrics.json when present. */
    public static AcheModelArtifact load(ObjectMapper mapper, Path artifactPath) {
        if (!Files.isRegularFile(artifactPath)) {
            throw new ModelNotLoadedException(
                    "AChE model artifact is missing at " + artifactPath.toAbsolutePath()
                    + ". Train it with kz.iitu.medicineplatform.ml.TrainAcheBaseline.");
        }
        JsonNode root;
        try {
            root = mapper.readTree(artifactPath.toFile());
        } catch (IOException exception) {
            throw new ModelNotLoadedException("Could not read the local AChE model artifact", exception);
        }

        int schemaVersion = root.path("schemaVersion").asInt(-1);
        if (schemaVersion != 1 && schemaVersion != 2) {
            throw new ModelNotLoadedException("Unsupported AChE artifact schemaVersion: " + schemaVersion);
        }
        if (!ACTIVITY_CODE.equals(root.path("activityCode").asText())) {
            throw new ModelNotLoadedException("The AChE artifact declares a different activity code");
        }

        JsonNode weightsNode = root.path("weights");
        if (!weightsNode.isArray() || weightsNode.isEmpty() || !root.path("bias").isNumber()) {
            throw new ModelNotLoadedException("The AChE artifact is missing weights or bias");
        }
        int expected = schemaVersion == 1
                ? LEGACY_FEATURE_COUNT
                : root.path("featureCount").asInt(kz.iitu.medicineplatform.chem.MoleculeFeaturizer.FINGERPRINT_BITS);
        if (weightsNode.size() != expected) {
            throw new ModelNotLoadedException(
                    "The AChE artifact has " + weightsNode.size() + " weights but " + expected + " were expected");
        }
        double[] weights = new double[weightsNode.size()];
        for (int i = 0; i < weights.length; i++) {
            if (!weightsNode.get(i).isNumber() || !Double.isFinite(weightsNode.get(i).asDouble())) {
                throw new ModelNotLoadedException("The AChE artifact contains a non-finite weight");
            }
            weights[i] = weightsNode.get(i).asDouble();
        }

        List<BitSet> domain = new ArrayList<>();
        JsonNode fingerprints = root.path("trainingFingerprints");
        if (fingerprints.isArray()) {
            for (JsonNode entry : fingerprints) {
                BitSet bits = new BitSet(expected);
                for (JsonNode bit : entry) {
                    bits.set(bit.asInt());
                }
                domain.add(bits);
            }
        }
        if (schemaVersion == 2 && domain.isEmpty()) {
            throw new ModelNotLoadedException(
                    "A schema 2 artifact must carry training fingerprints for the applicability domain");
        }

        return new AcheModelArtifact(schemaVersion,
                root.path("modelName").asText("AChE baseline"),
                root.path("modelVersion").asText("unknown"),
                ACTIVITY_CODE, weights, root.path("bias").asDouble(), domain,
                readMetrics(mapper, artifactPath).orElse(null));
    }

    /** metrics.json sits next to the artifact and is the only source of reported numbers. */
    private static Optional<JsonNode> readMetrics(ObjectMapper mapper, Path artifactPath) {
        Path metricsPath = artifactPath.toAbsolutePath().getParent() == null
                ? Path.of("metrics.json")
                : artifactPath.toAbsolutePath().getParent().resolve("metrics.json");
        if (!Files.isRegularFile(metricsPath)) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readTree(metricsPath.toFile()));
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    public double probability(double[] features) {
        double score = bias;
        for (int i = 0; i < weights.length; i++) {
            score += weights[i] * features[i];
        }
        score = Math.max(-30.0, Math.min(30.0, score));
        return 1.0 / (1.0 + Math.exp(-score));
    }
}
