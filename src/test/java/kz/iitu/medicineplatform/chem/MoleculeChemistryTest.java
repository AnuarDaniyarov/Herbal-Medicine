package kz.iitu.medicineplatform.chem;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Spec item C2: structures are parsed and standardized, and features describe the
 * molecule rather than the spelling of its SMILES.
 */
class MoleculeChemistryTest {

    private final MoleculeStandardizer standardizer = new MoleculeStandardizer();
    private final MoleculeFeaturizer featurizer = new MoleculeFeaturizer(standardizer);

    private static final String ASPIRIN = "CC(=O)Oc1ccccc1C(=O)O";

    @ParameterizedTest
    @DisplayName("C2: structurally invalid SMILES are rejected, not silently accepted")
    @ValueSource(strings = {
            "C1CC",             // unclosed ring, the spec's own example
            "c1ccccc",          // unclosed aromatic ring
            "C(",               // unclosed branch
            "C)",               // stray closing branch
            "[",                // unclosed bracket
            "]",                // stray closing bracket
            "C[",               // trailing open bracket
            "Xx",               // unknown element
            "C#%",              // bond to nothing
            "()",               // empty branch
            "C1CC1C1",          // unmatched second ring opening
            "C1CC2",            // two ring-opening digits, neither closed
            "C=1CC",            // unclosed ring with explicit bond
            "[Foo]",            // nonsense bracket atom
            "c1cccc1",          // five-membered aromatic carbon ring, not valid
            "C(C))C",           // extra closing branch
            "@",                // stereo marker alone
            "//",               // bond symbols alone
            "[C@@H](",          // unclosed branch after stereocentre
            "1234"              // ring closures without atoms
    })
    void invalidStructuresAreRejected(String smiles) {
        assertThrows(SmilesStructureException.class, () -> standardizer.standardize(smiles),
                () -> "expected rejection for: " + smiles);
    }

    @ParameterizedTest
    @DisplayName("C2: real structures are accepted")
    @ValueSource(strings = {
            "c1ccccc1",                 // benzene, the spec's example
            ASPIRIN,                    // aspirin, the spec's example
            "CCO",                      // ethanol
            "CN1C=NC2=C1C(=O)N(C)C(=O)N2C", // caffeine
            "OC(=O)CC(O)(CC(O)=O)C(O)=O"    // citric acid
    })
    void validStructuresAreAccepted(String smiles) {
        MoleculeStandardizer.Standardized result = standardizer.standardize(smiles);
        assertTrue(result.heavyAtomCount() > 0, smiles);
        assertTrue(result.canonicalSmiles() != null && !result.canonicalSmiles().isBlank(), smiles);
    }

    @Test
    @DisplayName("Blank input is rejected before parsing")
    void blankInputRejected() {
        assertThrows(SmilesStructureException.class, () -> standardizer.standardize(null));
        assertThrows(SmilesStructureException.class, () -> standardizer.standardize("   "));
    }

    @Test
    @DisplayName("C2: the same molecule written differently yields identical features")
    void equivalentSmilesShareFeatures() {
        // Benzoic acid, two valid spellings. The replaced n-gram featurizer hashed the
        // characters, so these two produced different vectors and different predictions.
        double[] first = featurizer.features("OC(=O)c1ccccc1");
        double[] second = featurizer.features("c1ccccc1C(O)=O");

        assertEquals("OC(=O)c1ccccc1".length() > 0, true);
        assertArrayEquals(first, second, 0.0,
                "features must describe the molecule, not the SMILES spelling");
    }

    @Test
    @DisplayName("Kekulized and aromatic spellings of benzene agree")
    void kekuleAndAromaticAgree() {
        assertArrayEquals(featurizer.features("c1ccccc1"), featurizer.features("C1=CC=CC=C1"), 0.0);
    }

    @Test
    @DisplayName("Different molecules do not collide into the same feature vector")
    void differentMoleculesDiffer() {
        assertNotEquals(
                java.util.Arrays.toString(featurizer.features("CCO")),
                java.util.Arrays.toString(featurizer.features(ASPIRIN)));
    }

    @Test
    @DisplayName("Counter-ions are stripped and the organic fragment survives")
    void saltsAreStripped() {
        MoleculeStandardizer.Standardized salt = standardizer.standardize("[Na+].[O-]C(=O)c1ccccc1");

        // Benzoate: six ring carbons, one carboxyl carbon, two oxygens.
        assertEquals(9, salt.heavyAtomCount(), "expected the benzoate fragment without sodium");
        assertTrue(!salt.canonicalSmiles().contains("Na"),
                "sodium must be gone, got: " + salt.canonicalSmiles());
    }

    @Test
    @DisplayName("Known gap: charges are not neutralized, so a salt differs from its acid")
    void neutralizationIsNotImplemented() {
        // Documents real behaviour rather than asserting a fix that is not in place.
        // Sodium benzoate reduces to the benzoate anion, which is not benzoic acid.
        // Closing this needs a neutralization step; until then the training set and the
        // query must both be supplied in the same protonation state.
        String acid = standardizer.canonicalize("OC(=O)c1ccccc1");
        String fromSalt = standardizer.canonicalize("[Na+].[O-]C(=O)c1ccccc1");

        assertNotEquals(acid, fromSalt,
                "if these ever match, neutralization has been added and this test should become an equality");
    }

    @Test
    @DisplayName("Known gap: hypervalent atoms pass standardization")
    void hypervalenceIsNotDetected() {
        // Five bonds on nitrogen is chemically impossible. Atom-type perception does run
        // here (cdk-atomtype is on the classpath, and MurckoFragmenter depends on it), but
        // it only fails to assign a type rather than raising, so the structure survives.
        // Rejecting it would need an explicit valence check; recorded so the gap is visible.
        assertEquals(6, standardizer.standardize("N(C)(C)(C)(C)C").heavyAtomCount());
    }

    @Test
    @DisplayName("Standardization is idempotent")
    void standardizationIsIdempotent() {
        String once = standardizer.canonicalize(ASPIRIN);
        String twice = standardizer.canonicalize(once);
        assertEquals(once, twice);
    }

    @Test
    @DisplayName("Fingerprints are the configured width and sparse")
    void fingerprintShape() {
        double[] features = featurizer.features(ASPIRIN);
        assertEquals(MoleculeFeaturizer.FINGERPRINT_BITS, features.length);
        long set = java.util.Arrays.stream(features).filter(v -> v != 0.0).count();
        assertTrue(set > 0 && set < MoleculeFeaturizer.FINGERPRINT_BITS,
                "expected a sparse fingerprint, got " + set + " set bits");
    }

    @Test
    @DisplayName("Tanimoto similarity behaves: identical is 1, related exceeds unrelated")
    void tanimotoOrdering() {
        var aspirin = featurizer.fingerprintBits(ASPIRIN);
        var salicylic = featurizer.fingerprintBits("OC(=O)c1ccccc1O");
        var ethanol = featurizer.fingerprintBits("CCO");

        assertEquals(1.0, MoleculeFeaturizer.tanimoto(aspirin, aspirin), 1e-12);
        assertTrue(MoleculeFeaturizer.tanimoto(aspirin, salicylic) > MoleculeFeaturizer.tanimoto(aspirin, ethanol),
                "aspirin must resemble salicylic acid more than ethanol");
    }
}
