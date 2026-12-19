package kz.iitu.medicineplatform.ml;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kz.iitu.medicineplatform.chem.MoleculeFeaturizer;
import kz.iitu.medicineplatform.chem.MoleculeStandardizer;
import kz.iitu.medicineplatform.chem.SmilesStructureException;

/**
 * Builds the AChE training set from the processed IMPPAT export.
 *
 * <p>Label: IC50 at or below 10 micromolar counts as active, matching the threshold the
 * registered model version declares.
 *
 * <p>Two things differ from the earlier PowerShell script, both recorded in the run
 * report so the change is visible rather than silent:
 * <ul>
 *   <li>Compounds are deduplicated by canonical structure, not by source identifier,
 *       so the same molecule exported twice cannot land in both train and test.</li>
 *   <li>Censored measurements of the form {@code > X} are kept when X is at or above
 *       the threshold, because such a compound is definitely inactive. The old script
 *       discarded all of them, losing usable negatives.</li>
 * </ul>
 */
public final class AcheDataset {

    public static final String ACTIVITY_CODE = "imppat_ic50_e662faf14ac2";
    public static final double THRESHOLD_NM = 10_000.0;

    public record Compound(String externalId, String canonicalSmiles, String scaffold, int label,
                           double[] features, BitSet fingerprint) {}

    public record LoadReport(List<Compound> compounds, int measurementRows, int usedEqual, int usedCensored,
                             int unparsableStructures, int conflictingLabels, int duplicateStructures,
                             int distinctScaffolds, int chemblRows, int chemblMatchedCompounds) {}

    private AcheDataset() {}

    public static LoadReport load(Path processedDirectory) throws IOException {
        MoleculeStandardizer standardizer = new MoleculeStandardizer();
        MoleculeFeaturizer featurizer = new MoleculeFeaturizer(standardizer);

        CsvTable compoundTable = CsvTable.read(processedDirectory.resolve("compounds.csv"));
        Map<String, String> smilesByExternalId = new HashMap<>();
        // Full InChIKey is the only accepted merge key for the ChEMBL side: a match on
        // the first block alone can join molecules that differ in stereochemistry
        // (docs/data-audit.md). The first compound wins if a key repeats.
        Map<String, String> externalIdByInchiKey = new HashMap<>();
        for (String[] row : compoundTable.rows()) {
            String externalId = compoundTable.value(row, "external_id");
            String smiles = compoundTable.value(row, "canonical_smiles");
            if (!externalId.isBlank() && !smiles.isBlank()) {
                smilesByExternalId.put(externalId, smiles);
                String inchiKey = compoundTable.value(row, "inchi_key").trim().toUpperCase(java.util.Locale.ROOT);
                if (inchiKey.length() == 27) {
                    externalIdByInchiKey.putIfAbsent(inchiKey, externalId);
                }
            }
        }

        CsvTable measurementTable = CsvTable.read(processedDirectory.resolve("measurements.csv"));
        // external id -> the labels its measurements imply; a compound with both is dropped.
        Map<String, java.util.Set<Integer>> labelsByCompound = new LinkedHashMap<>();
        int measurementRows = 0;
        int usedEqual = 0;
        int usedCensored = 0;

        for (String[] row : measurementTable.rows()) {
            if (!ACTIVITY_CODE.equals(measurementTable.value(row, "activity_code"))) continue;
            measurementRows++;
            if (!"nM".equals(measurementTable.value(row, "unit"))) continue;
            String externalId = measurementTable.value(row, "compound_external_id");
            if (!smilesByExternalId.containsKey(externalId)) continue;

            double value;
            try {
                value = Double.parseDouble(measurementTable.value(row, "measurement_value"));
            } catch (NumberFormatException exception) {
                continue;
            }
            if (!(value > 0.0) || !Double.isFinite(value)) continue;

            String relation = measurementTable.value(row, "relation");
            Integer label = null;
            if ("=".equals(relation)) {
                label = value <= THRESHOLD_NM ? 1 : 0;
                usedEqual++;
            } else if ((">".equals(relation) || ">=".equals(relation)) && value >= THRESHOLD_NM) {
                // IC50 greater than the threshold: inactive without ambiguity.
                label = 0;
                usedCensored++;
            }
            if (label != null) {
                labelsByCompound.computeIfAbsent(externalId, key -> new java.util.HashSet<>()).add(label);
            }
        }

        // Second source: ChEMBL measurements for the same target, matched by full
        // InChIKey (R15). Optional on purpose, so a clone without network trains on
        // IMPPAT alone. Labels go into the same map, which means a compound labelled
        // both ways across the two sources is dropped as conflicting rather than
        // silently resolved in favour of one source.
        Path chemblCsv = processedDirectory.resolve("chembl-ache.csv");
        int chemblRows = 0;
        java.util.Set<String> chemblMatched = new java.util.HashSet<>();
        if (java.nio.file.Files.exists(chemblCsv)) {
            CsvTable chemblTable = CsvTable.read(chemblCsv);
            for (String[] row : chemblTable.rows()) {
                chemblRows++;
                String inchiKey = chemblTable.value(row, "inchi_key").trim().toUpperCase(java.util.Locale.ROOT);
                String externalId = externalIdByInchiKey.get(inchiKey);
                if (externalId == null) continue;

                double value;
                try {
                    value = Double.parseDouble(chemblTable.value(row, "standard_value"));
                } catch (NumberFormatException exception) {
                    continue;
                }
                if (!(value > 0.0) || !Double.isFinite(value)) continue;

                // Same rules as the IMPPAT side, deliberately: an exact value, or a
                // censored one that puts the compound beyond the threshold either way.
                String relation = chemblTable.value(row, "relation");
                Integer label = null;
                if ("=".equals(relation)) {
                    label = value <= THRESHOLD_NM ? 1 : 0;
                    usedEqual++;
                } else if ((">".equals(relation) || ">=".equals(relation)) && value >= THRESHOLD_NM) {
                    label = 0;
                    usedCensored++;
                }
                if (label != null) {
                    labelsByCompound.computeIfAbsent(externalId, key -> new java.util.HashSet<>()).add(label);
                    chemblMatched.add(externalId);
                }
            }
            measurementRows += chemblRows;
        }

        int conflicting = 0;
        int unparsable = 0;
        int duplicates = 0;
        Map<String, Compound> byStructure = new LinkedHashMap<>();

        for (Map.Entry<String, java.util.Set<Integer>> entry : labelsByCompound.entrySet()) {
            if (entry.getValue().size() != 1) {
                conflicting++;
                continue;
            }
            int label = entry.getValue().iterator().next();
            String rawSmiles = smilesByExternalId.get(entry.getKey());
            MoleculeStandardizer.Standardized molecule;
            try {
                molecule = standardizer.standardize(rawSmiles);
            } catch (SmilesStructureException exception) {
                unparsable++;
                continue;
            }
            String canonical = molecule.canonicalSmiles();
            Compound existing = byStructure.get(canonical);
            if (existing != null) {
                duplicates++;
                if (existing.label() != label) {
                    // The same structure labelled both ways: drop it rather than pick a side.
                    byStructure.remove(canonical);
                    conflicting++;
                }
                continue;
            }
            byStructure.put(canonical, new Compound(entry.getKey(), canonical,
                    MurckoScaffolds.of(molecule), label,
                    featurizer.features(molecule), featurizer.fingerprintBits(molecule)));
        }

        List<Compound> compounds = new ArrayList<>(byStructure.values());
        long scaffolds = compounds.stream().map(Compound::scaffold).distinct().count();
        return new LoadReport(compounds, measurementRows, usedEqual, usedCensored, unparsable,
                conflicting, duplicates, (int) scaffolds, chemblRows, chemblMatched.size());
    }
}
