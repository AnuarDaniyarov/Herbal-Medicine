-- The profile description was enriched from botanical references but has not
-- undergone a local expert review. Do not retain its former verified flag.
UPDATE plants
SET review_status = 'UNVERIFIED'
WHERE lower(trim(scientific_name)) = lower('Bidens tripartita')
  AND description LIKE 'Bidens tripartita L. — однолетнее растение семейства Asteraceae.%'
  AND review_status = 'VERIFIED';
