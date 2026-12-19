package kz.iitu.medicineplatform.chem;

import java.util.BitSet;
import org.openscience.cdk.exception.CDKException;
import org.openscience.cdk.fingerprint.CircularFingerprinter;
import org.openscience.cdk.fingerprint.IBitFingerprint;
import org.springframework.stereotype.Component;

/**
 * Structural features for the AChE baseline: ECFP4 circular fingerprints.
 *
 * <p>This is deliberately the ONLY featurizer in the project. Training and
 * inference must derive features the same way, or the model scores inputs it was
 * never trained to read; a test asserts the two paths agree.
 *
 * <p>A circular fingerprint describes each atom's surrounding substructure up to a
 * radius, so chemically similar molecules share bits. The replaced implementation
 * hashed character n-grams of the SMILES text, which carried no structural meaning.
 *
 * <p>{@link CircularFingerprinter} is not thread safe and is therefore per thread.
 */
@Component
public class MoleculeFeaturizer {

    /** ECFP4 means circular substructures up to radius 2, the common default. */
    public static final int FINGERPRINT_BITS = 2048;

    private static final ThreadLocal<CircularFingerprinter> FINGERPRINTER = ThreadLocal.withInitial(
            () -> new CircularFingerprinter(CircularFingerprinter.CLASS_ECFP4, FINGERPRINT_BITS));

    private final MoleculeStandardizer standardizer;

    public MoleculeFeaturizer(MoleculeStandardizer standardizer) {
        this.standardizer = standardizer;
    }

    /** Standardizes the SMILES and returns its fingerprint as a dense 0/1 vector. */
    public double[] features(String smiles) {
        return features(standardizer.standardize(smiles));
    }

    public double[] features(MoleculeStandardizer.Standardized molecule) {
        BitSet bits = fingerprintBits(molecule);
        double[] vector = new double[FINGERPRINT_BITS];
        for (int bit = bits.nextSetBit(0); bit >= 0; bit = bits.nextSetBit(bit + 1)) {
            vector[bit] = 1.0;
        }
        return vector;
    }

    /** The set bits themselves, for Tanimoto similarity in the applicability domain. */
    public BitSet fingerprintBits(MoleculeStandardizer.Standardized molecule) {
        try {
            IBitFingerprint fingerprint = FINGERPRINTER.get().getBitFingerprint(molecule.molecule());
            return fingerprint.asBitSet();
        } catch (CDKException exception) {
            throw new SmilesStructureException(
                    "Could not compute a fingerprint for this structure: " + exception.getMessage(), exception);
        }
    }

    public BitSet fingerprintBits(String smiles) {
        return fingerprintBits(standardizer.standardize(smiles));
    }

    /** Tanimoto similarity between two fingerprints: shared bits over union of bits. */
    public static double tanimoto(BitSet left, BitSet right) {
        BitSet intersection = (BitSet) left.clone();
        intersection.and(right);
        int shared = intersection.cardinality();
        int union = left.cardinality() + right.cardinality() - shared;
        return union == 0 ? 0.0 : (double) shared / union;
    }
}
