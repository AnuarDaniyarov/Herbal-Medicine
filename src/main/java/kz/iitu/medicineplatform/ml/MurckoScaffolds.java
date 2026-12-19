package kz.iitu.medicineplatform.ml;

import kz.iitu.medicineplatform.chem.MoleculeStandardizer;
import org.openscience.cdk.fragment.MurckoFragmenter;

/**
 * Bemis-Murcko scaffolds, used to group molecules for an honest split (spec item C3).
 *
 * <p>A random split puts close analogues on both sides, so the test set is partly
 * memorised and the metrics flatter the model. Splitting by scaffold forces the
 * test set to contain ring systems the model never saw.
 *
 * <p>{@link MurckoFragmenter} is not thread safe and is therefore held per thread.
 */
public final class MurckoScaffolds {

    /** Molecules with no ring system share this group; they cannot be told apart by scaffold. */
    public static final String ACYCLIC = "<acyclic>";

    private static final ThreadLocal<MurckoFragmenter> FRAGMENTER =
            ThreadLocal.withInitial(() -> new MurckoFragmenter(true, 3));

    private MurckoScaffolds() {}

    /**
     * The scaffold SMILES for a standardized molecule, or {@link #ACYCLIC} when the
     * molecule has no ring system. Failures fall back to the molecule itself, which
     * puts it in its own group rather than silently merging it with others.
     */
    public static String of(MoleculeStandardizer.Standardized molecule) {
        try {
            MurckoFragmenter fragmenter = FRAGMENTER.get();
            fragmenter.generateFragments(molecule.molecule());
            String[] frameworks = fragmenter.getFrameworks();
            if (frameworks != null && frameworks.length > 0) {
                String longest = frameworks[0];
                for (String framework : frameworks) {
                    if (framework.length() > longest.length()) {
                        longest = framework;
                    }
                }
                return longest;
            }
            String[] ringSystems = fragmenter.getRingSystems();
            if (ringSystems != null && ringSystems.length > 0) {
                return ringSystems[0];
            }
            return ACYCLIC;
        } catch (Exception exception) {
            return "<unfragmented>" + molecule.canonicalSmiles();
        }
    }
}
