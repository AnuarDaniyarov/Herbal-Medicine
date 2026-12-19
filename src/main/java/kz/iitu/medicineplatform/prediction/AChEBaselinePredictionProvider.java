package kz.iitu.medicineplatform.prediction;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.BitSet;
import kz.iitu.medicineplatform.chem.MoleculeFeaturizer;
import kz.iitu.medicineplatform.chem.MoleculeStandardizer;
import kz.iitu.medicineplatform.chem.SmilesStructureException;

/**
 * Scores a structure against the local AChE baseline.
 *
 * <p>Features come from {@link MoleculeFeaturizer}, the same component the trainer uses,
 * so inference cannot drift from training. The schema 1 artifact is still accepted and
 * scored with the retired n-gram features, because an existing deployment should keep
 * answering until it is retrained rather than start failing.
 */
public class AChEBaselinePredictionProvider implements PredictionProvider {

    /**
     * Below this Tanimoto similarity to the nearest training compound a query counts as
     * out of domain. The spec suggests 0.3 and asks for it to be refined on the data;
     * with 96 training compounds it is a coarse guard, not a calibrated boundary.
     */
    static final double DOMAIN_SIMILARITY_THRESHOLD = 0.30;

    private static final int LEGACY_FEATURE_COUNT = 256;

    private final ObjectMapper objectMapper;
    private final Path modelPath;
    private final MoleculeFeaturizer featurizer;
    private final MoleculeStandardizer standardizer;
    private volatile AcheModelArtifact artifact;

    public AChEBaselinePredictionProvider(ObjectMapper objectMapper, String modelPath,
                                          MoleculeStandardizer standardizer, MoleculeFeaturizer featurizer) {
        this.objectMapper = objectMapper;
        this.modelPath = Path.of(modelPath);
        this.standardizer = standardizer;
        this.featurizer = featurizer;
    }

    @Override
    public PredictionResult evaluate(String smiles, String activityCode, ModelVersion modelVersion) {
        if (!"ML_BASELINE".equalsIgnoreCase(modelVersion.getExecutionType())) {
            throw new UnsupportedPredictionActivityException();
        }
        if (!AcheModelArtifact.ACTIVITY_CODE.equals(activityCode)
                || !AcheModelArtifact.ACTIVITY_CODE.equals(modelVersion.getActivityCode())) {
            throw new UnsupportedPredictionActivityException();
        }

        AcheModelArtifact model = loadArtifact();
        String warning = AcheWarningText.from(model.metrics());
        String confidence = "EXPLORATORY";
        double probability;

        if (model.legacyNgramModel()) {
            // Retired path: text features, so no structure parsing and no domain check.
            probability = model.probability(legacyFeatures(requireParsableSmiles(smiles)));
            warning = warning + " Scored by the retired n-gram artifact (schema 1): features describe the "
                    + "SMILES text rather than the structure. Retrain to use structural fingerprints.";
        } else {
            MoleculeStandardizer.Standardized molecule = standardize(smiles);
            double[] features = featurizer.features(molecule);
            probability = model.probability(features);

            BitSet fingerprint = featurizer.fingerprintBits(molecule);
            double nearest = nearestTrainingSimilarity(fingerprint, model);
            if (nearest < DOMAIN_SIMILARITY_THRESHOLD) {
                confidence = "EXPLORATORY_OUT_OF_DOMAIN";
                warning = warning + AcheWarningText.outOfDomainNote(nearest, DOMAIN_SIMILARITY_THRESHOLD);
            }
        }

        String label = probability >= 0.5
                ? "LIKELY_ACTIVE_AT_IC50_10UM_THRESHOLD"
                : "LIKELY_BELOW_IC50_10UM_THRESHOLD";
        // Uncertainty stays empty on purpose: the previous 4p(1-p) was a function of the
        // point estimate, not an uncertainty. A real one needs an ensemble or a conformal
        // interval, which this artifact does not carry.
        return new PredictionResult(label, null, BigDecimal.valueOf(probability), null,
                confidence, "ML_BASELINE", warning);
    }

    /** Eagerly loads and validates the artifact; used at startup to decide is_active. */
    public AcheModelArtifact loadArtifact() {
        AcheModelArtifact current = artifact;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (artifact == null) {
                artifact = AcheModelArtifact.load(objectMapper, modelPath);
            }
            return artifact;
        }
    }

    private MoleculeStandardizer.Standardized standardize(String smiles) {
        try {
            return standardizer.standardize(smiles);
        } catch (SmilesStructureException exception) {
            throw new InvalidSmilesException(exception.getMessage());
        }
    }

    private String requireParsableSmiles(String smiles) {
        standardize(smiles);
        return smiles.trim();
    }

    private static double nearestTrainingSimilarity(BitSet query, AcheModelArtifact model) {
        double best = 0.0;
        for (BitSet trainingFingerprint : model.trainingFingerprints()) {
            best = Math.max(best, MoleculeFeaturizer.tanimoto(query, trainingFingerprint));
        }
        return best;
    }

    /** Features of the retired schema 1 artifact: hashed character n-grams of the SMILES. */
    static double[] legacyFeatures(String smiles) {
        double[] vector = new double[LEGACY_FEATURE_COUNT];
        String padded = "^" + smiles.trim() + "$";
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (int width : new int[]{2, 3}) {
                for (int i = 0; i <= padded.length() - width; i++) {
                    byte[] hash = digest.digest(padded.substring(i, i + width).getBytes(StandardCharsets.UTF_8));
                    int value = ByteBuffer.wrap(hash, 0, Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    int index = Math.abs(value % LEGACY_FEATURE_COUNT);
                    vector[index] += (value & Integer.MIN_VALUE) == 0 ? 1.0 : -1.0;
                }
            }
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
        double squaredNorm = 0.0;
        for (double value : vector) {
            squaredNorm += value * value;
        }
        double norm = Math.sqrt(squaredNorm);
        if (norm > 0.0) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] /= norm;
            }
        }
        return vector;
    }
}
