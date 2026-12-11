-- Registers the ECFP4 baseline that replaces the n-gram model (spec items C1-C4).
--
-- Two deliberate differences from V5, which registered the previous model:
--
-- 1. No metrics are written here. V5 and V6 typed them into SQL, the documentation
--    repeated them and a constant in the provider repeated them again, so they drifted
--    apart the moment the model was retrained. AcheModelActivation now copies them from
--    the artifact's metrics.json at startup, and metrics_json starts empty.
--
-- 2. is_active is FALSE. A migration cannot know whether the artifact file exists, and
--    V5 declaring the model active is why a clean clone advertised a model it could not
--    run. Activation happens at startup only after the artifact loads and its version
--    matches this row; otherwise the endpoint answers 503 MODEL_NOT_LOADED.
--
-- The 0.1.0 row stays for history. Startup deactivates it, because the artifact on disk
-- declares 0.2.0.

INSERT INTO model_versions (name, version, activity_code, execution_type, training_data_description,
                            metrics_json, is_active)
SELECT
    'AChE ECFP4 logistic baseline',
    '0.2.0',
    'imppat_ic50_e662faf14ac2',
    'ML_BASELINE',
    'Locally trained on the IMPPAT 3.0 import: ECFP4 fingerprints (radius 2, 2048 bits) of standardized structures. Exact IC50 measurements in nM plus censored measurements above the threshold, deduplicated by canonical structure. Labels use the exploratory IC50 <= 10,000 nM threshold. Evaluated by scaffold-grouped cross-validation; see metrics.json.',
    NULL,
    FALSE
WHERE NOT EXISTS (
    SELECT 1 FROM model_versions
    WHERE activity_code = 'imppat_ic50_e662faf14ac2' AND version = '0.2.0'
);
