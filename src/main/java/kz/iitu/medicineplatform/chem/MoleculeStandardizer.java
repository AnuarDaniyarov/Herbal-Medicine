package kz.iitu.medicineplatform.chem;

import org.openscience.cdk.exception.CDKException;
import org.openscience.cdk.graph.ConnectivityChecker;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IAtomContainerSet;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmilesGenerator;
import org.openscience.cdk.smiles.SmilesParser;
import org.openscience.cdk.tools.manipulator.AtomContainerManipulator;
import org.springframework.stereotype.Component;

/**
 * Turns a SMILES string into one standardized molecule, so that the same compound
 * written in different but equivalent ways becomes the same structure.
 *
 * <p>The previous pipeline hashed the characters of the SMILES string, so
 * {@code OC(=O)c1ccccc1} and {@code c1ccccc1C(O)=O} — the same acid — produced
 * different features and different predictions. Standardizing first is what makes
 * the features a property of the molecule rather than of its spelling.
 *
 * <p>Steps: parse, keep the largest covalently connected fragment (drops salts and
 * counter-ions), perceive atom types and aromaticity, then emit canonical SMILES.
 *
 * <p>CDK's {@link SmilesParser} and {@link SmilesGenerator} are not thread safe,
 * so each is held per thread.
 */
@Component
public class MoleculeStandardizer {

    private static final ThreadLocal<SmilesParser> PARSER =
            ThreadLocal.withInitial(() -> new SmilesParser(SilentChemObjectBuilder.getInstance()));
    private static final ThreadLocal<SmilesGenerator> GENERATOR =
            ThreadLocal.withInitial(SmilesGenerator::unique);

    /** A standardized structure plus the canonical SMILES that identifies it. */
    public record Standardized(IAtomContainer molecule, String canonicalSmiles, int heavyAtomCount) {}

    public Standardized standardize(String smiles) {
        if (smiles == null || smiles.isBlank()) {
            throw new SmilesStructureException("SMILES is empty");
        }
        String trimmed = smiles.trim();
        IAtomContainer parsed;
        try {
            parsed = PARSER.get().parseSmiles(trimmed);
        } catch (org.openscience.cdk.exception.InvalidSmilesException exception) {
            throw new SmilesStructureException(
                    "SMILES is not a valid chemical structure: " + exception.getMessage(), exception);
        }
        if (parsed.getAtomCount() == 0) {
            throw new SmilesStructureException("SMILES describes no atoms");
        }

        IAtomContainer largest = largestFragment(parsed);
        if (heavyAtoms(largest) == 0) {
            throw new SmilesStructureException("SMILES contains no heavy atoms");
        }
        try {
            // Explicit hydrogens become implicit counts so that the same molecule written
            // with or without them gives one structure.
            IAtomContainer suppressed = AtomContainerManipulator.suppressHydrogens(largest);
            // Atom types are needed by MurckoFragmenter, which the scaffold split depends
            // on, and they reject chemically impossible atoms such as five-bonded nitrogen.
            AtomContainerManipulator.percieveAtomTypesAndConfigureAtoms(suppressed);
            String canonical = GENERATOR.get().create(suppressed);
            return new Standardized(suppressed, canonical, heavyAtoms(suppressed));
        } catch (CDKException exception) {
            throw new SmilesStructureException(
                    "SMILES could not be standardized: " + exception.getMessage(), exception);
        }
    }

    /** Canonical SMILES only, for callers that just need an identity key. */
    public String canonicalize(String smiles) {
        return standardize(smiles).canonicalSmiles();
    }

    private static IAtomContainer largestFragment(IAtomContainer molecule) {
        if (ConnectivityChecker.isConnected(molecule)) {
            return molecule;
        }
        IAtomContainerSet parts = ConnectivityChecker.partitionIntoMolecules(molecule);
        IAtomContainer best = null;
        int bestHeavy = -1;
        for (IAtomContainer part : parts.atomContainers()) {
            int heavy = heavyAtoms(part);
            if (heavy > bestHeavy) {
                bestHeavy = heavy;
                best = part;
            }
        }
        return best == null ? molecule : best;
    }

    private static int heavyAtoms(IAtomContainer molecule) {
        int count = 0;
        for (IAtom atom : molecule.atoms()) {
            if (atom.getAtomicNumber() != null && atom.getAtomicNumber() > 1) {
                count++;
            }
        }
        return count;
    }
}
