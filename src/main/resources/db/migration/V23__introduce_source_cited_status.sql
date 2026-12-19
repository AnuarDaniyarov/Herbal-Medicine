-- Introduces the SOURCE_CITED review status (defect R1 / spec item D1, variant 2).
--
-- V14 demoted every self-assigned VERIFIED claim to UNVERIFIED because no human
-- expert had reviewed it. That was honest but left the public API, the unified
-- search and the assistant with nothing to serve. SOURCE_CITED restores the
-- content while stating what it actually is: compiled from a cited source and
-- NOT checked by an expert. VERIFIED still requires a named reviewer plus a row
-- in knowledge_claim_reviews, which chk_claims_verified_has_reviewer enforces.
--
-- Scope: only knowledge_claims accepts the new status. plants, plant_names,
-- preparations and preparation_ingredients keep the original four values.

ALTER TABLE knowledge_claims
    DROP CONSTRAINT IF EXISTS ck_knowledge_claim_review;

ALTER TABLE knowledge_claims
    ADD CONSTRAINT ck_knowledge_claim_review
        CHECK (review_status IN ('UNVERIFIED', 'PENDING', 'SOURCE_CITED', 'VERIFIED', 'REJECTED'));

-- Promote the seed claims that V14 demoted. A claim qualifies only when it can
-- be traced back to a source: it must carry both a source and a locator, and it
-- must never have been reviewed or rejected by a human.
UPDATE knowledge_claims
SET review_status = 'SOURCE_CITED'
WHERE review_status = 'UNVERIFIED'
  AND source_id IS NOT NULL
  AND source_locator IS NOT NULL
  AND TRIM(source_locator) <> ''
  AND reviewed_by IS NULL
  AND reviewed_at IS NULL
  AND NOT EXISTS (
      SELECT 1
      FROM knowledge_claim_reviews review_event
      WHERE review_event.claim_id = knowledge_claims.id
  );
