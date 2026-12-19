-- Expose the AChE activity used by the exploratory prediction model in the assay catalog.
-- The model version and the assay catalog are separate records; registering one does not
-- automatically make the activity selectable by clients.
INSERT INTO assays (activity_code, name, target_name, assay_type, description, standard_unit)
SELECT
    'imppat_ic50_e662faf14ac2',
    'Human acetylcholinesterase IC50 (IMPPAT)',
    'Acetylcholinesterase (AChE), human',
    'IC50',
    'Research-only activity used by the exploratory AChE baseline. Predictions are computational estimates, not experimental measurements or clinical guidance.',
    'nM'
WHERE NOT EXISTS (
    SELECT 1 FROM assays WHERE activity_code = 'imppat_ic50_e662faf14ac2'
);
