package kz.iitu.medicineplatform.ml;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the ChEMBL merge (R15). The merge key is the whole InChIKey: a match on the
 * first block alone joins molecules that differ in stereochemistry, which is exactly
 * what docs/data-audit.md refused to accept as a match.
 */
class AcheDatasetChemblMergeTest {

    // Caffeine, aspirin, paracetamol: three real, parsable, distinct structures.
    private static final String CAFFEINE = "CN1C=NC2=C1C(=O)N(C)C(=O)N2C";
    private static final String ASPIRIN = "CC(=O)Oc1ccccc1C(=O)O";
    private static final String PARACETAMOL = "CC(=O)Nc1ccc(O)cc1";

    private static final String KEY_CAFFEINE = "RYYVLZVUVIJVGH-UHFFFAOYSA-N";
    private static final String KEY_ASPIRIN = "BSYNRYMUTXBXSQ-UHFFFAOYSA-N";
    private static final String KEY_PARACETAMOL = "RZVAJINKPMORJF-UHFFFAOYSA-N";
    /** Same first block as paracetamol, different stereo/protonation suffix. */
    private static final String KEY_PARACETAMOL_OTHER_STEREO = "RZVAJINKPMORJF-XYZZYABCSA-N";

    private void writeInputs(Path dir, String chemblCsv) throws Exception {
        Files.writeString(dir.resolve("compounds.csv"), """
                "external_id","name","canonical_smiles","inchi_key"
                "IMP-1","Caffeine","%s","%s"
                "IMP-2","Aspirin","%s","%s"
                "IMP-3","Paracetamol","%s","%s"
                """.formatted(CAFFEINE, KEY_CAFFEINE, ASPIRIN, KEY_ASPIRIN, PARACETAMOL, KEY_PARACETAMOL));
        // Only caffeine carries an IMPPAT measurement; the others can arrive from ChEMBL.
        Files.writeString(dir.resolve("measurements.csv"), """
                "compound_external_id","activity_code","source_code","measurement_value","unit","relation","experimental_conditions","quality_status"
                "IMP-1","%s","src","500","nM","=","",""
                """.formatted(AcheDataset.ACTIVITY_CODE));
        if (chemblCsv != null) {
            Files.writeString(dir.resolve("chembl-ache.csv"), chemblCsv);
        }
    }

    @Test
    @DisplayName("A full InChIKey match adds the ChEMBL compound; a first-block-only match does not")
    void mergesOnFullInchiKeyOnly(@TempDir Path dir) throws Exception {
        writeInputs(dir, """
                inchi_key,molecule_chembl_id,standard_value,relation,assay_chembl_id
                %s,CHEMBL25,100,=,A1
                %s,CHEMBL112,250,=,A2
                """.formatted(KEY_ASPIRIN, KEY_PARACETAMOL_OTHER_STEREO));

        AcheDataset.LoadReport report = AcheDataset.load(dir);

        assertEquals(2, report.compounds().size(), "caffeine from IMPPAT plus aspirin from ChEMBL");
        assertEquals(1, report.chemblMatchedCompounds(), "only aspirin matches on the whole key");
        assertEquals(2, report.chemblRows(), "both ChEMBL rows are counted as read");
        assertTrue(report.compounds().stream().anyMatch(c -> "IMP-2".equals(c.externalId())),
                "aspirin must be present, matched through ChEMBL");
        assertFalse(report.compounds().stream().anyMatch(c -> "IMP-3".equals(c.externalId())),
                "paracetamol differs after the first block and must not be merged");
    }

    @Test
    @DisplayName("Labels conflicting between IMPPAT and ChEMBL drop the compound instead of picking a side")
    void conflictingLabelsAcrossSourcesDropTheCompound(@TempDir Path dir) throws Exception {
        // IMPPAT says 500 nM (active); ChEMBL says exactly 50000 nM (inactive).
        writeInputs(dir, """
                inchi_key,molecule_chembl_id,standard_value,relation,assay_chembl_id
                %s,CHEMBL113,50000,=,A3
                """.formatted(KEY_CAFFEINE));

        AcheDataset.LoadReport report = AcheDataset.load(dir);

        assertEquals(0, report.compounds().size(), "the only compound is labelled both ways");
        assertEquals(1, report.conflictingLabels());
    }

    @Test
    @DisplayName("Training works with no ChEMBL file at all")
    void worksWithoutTheChemblFile(@TempDir Path dir) throws Exception {
        writeInputs(dir, null);

        AcheDataset.LoadReport report = AcheDataset.load(dir);

        assertEquals(1, report.compounds().size());
        assertEquals(0, report.chemblRows());
        assertEquals(0, report.chemblMatchedCompounds());
    }

    @Test
    @DisplayName("A censored ChEMBL value beyond the threshold is kept as an inactive label")
    void censoredChemblValueBecomesInactive(@TempDir Path dir) throws Exception {
        writeInputs(dir, """
                inchi_key,molecule_chembl_id,standard_value,relation,assay_chembl_id
                %s,CHEMBL25,50000,>,A4
                %s,CHEMBL114,5,<,A5
                """.formatted(KEY_ASPIRIN, KEY_PARACETAMOL));

        AcheDataset.LoadReport report = AcheDataset.load(dir);

        assertTrue(report.compounds().stream()
                        .anyMatch(c -> "IMP-2".equals(c.externalId()) && c.label() == 0),
                "'> 50000 nM' puts aspirin beyond the threshold, so it is inactive");
        assertFalse(report.compounds().stream().anyMatch(c -> "IMP-3".equals(c.externalId())),
                "'<' is not interpreted: the loader only accepts '=' and '>' beyond the threshold");
    }
}
