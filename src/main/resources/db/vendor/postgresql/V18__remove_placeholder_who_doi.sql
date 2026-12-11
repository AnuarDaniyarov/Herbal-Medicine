-- The WHO monograph is identified by its official publication URL and ISBN,
-- not by the synthetic DOI value that was previously placed in this field.
UPDATE sources
SET doi = NULL
WHERE lower(trim(title)) = lower('WHO Monographs on Selected Medicinal Plants')
  AND doi = '10.2471/WHO_MONOGRAPHS';
