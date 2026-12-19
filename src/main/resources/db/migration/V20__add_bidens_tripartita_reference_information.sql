-- Source-backed botanical and ethnopharmacological reference material for
-- Bidens tripartita. New claims are deliberately pending expert review.
ALTER TABLE knowledge_claims DROP CONSTRAINT ck_knowledge_claim_type;
ALTER TABLE knowledge_claims
    ADD CONSTRAINT ck_knowledge_claim_type
        CHECK (claim_type IN ('INDICATION', 'CONTRAINDICATION', 'INTERACTION', 'GENERAL_INFO'));

INSERT INTO sources (title, authors, publication_year, doi, url, source_type, license_note)
SELECT 'Flora of China, Volume 20–21: Bidens tripartita',
       'Flora of China Editorial Committee', 2011, NULL,
       'https://efloras.org/florataxon.aspx?flora_id=2&taxon_id=200023540',
       'FLORA', 'Botanical reference; entry for Bidens tripartita, p. 858'
WHERE NOT EXISTS (
    SELECT 1 FROM sources
    WHERE lower(trim(title)) = lower('Flora of China, Volume 20–21: Bidens tripartita')
);

INSERT INTO sources (title, authors, publication_year, doi, url, source_type, license_note)
SELECT 'Plants of the World Online: Bidens tripartita',
       'Royal Botanic Gardens, Kew', NULL, NULL,
       'https://powo.science.kew.org/taxon/urn:lsid:ipni.org:names:185293-1/general-information',
       'TAXONOMIC_DATABASE', 'Taxonomic and distribution reference'
WHERE NOT EXISTS (
    SELECT 1 FROM sources
    WHERE lower(trim(title)) = lower('Plants of the World Online: Bidens tripartita')
);

INSERT INTO sources (title, authors, publication_year, doi, url, source_type, license_note)
SELECT 'Medicinal Plants of the Russian Pharmacopoeia: their history and applications',
       'Shikov AN, Pozharitskaya ON, Makarov VG, Wagner H, Verpoorte R, Heinrich M',
       2014, '10.1016/j.jep.2014.04.007',
       'https://doi.org/10.1016/j.jep.2014.04.007',
       'REVIEW', 'Open access under CC BY 3.0'
WHERE NOT EXISTS (
    SELECT 1 FROM sources
    WHERE lower(trim(title)) = lower('Medicinal Plants of the Russian Pharmacopoeia: their history and applications')
);

INSERT INTO plants (scientific_name, display_name, family, description, name_ru,
                    synonyms, distribution_regions, used_parts, review_status)
SELECT 'Bidens tripartita', 'Bidens tripartita L.', 'Asteraceae',
       'Однолетнее травянистое растение семейства Asteraceae. Ботаническое описание, местообитание и сведения о традиционном применении приведены в связанных источниковых утверждениях; медицинская эффективность и безопасность ими не устанавливаются.',
       'Череда трёхраздельная',
       'Bidens tripartita L.; трёхраздельная череда',
       'Умеренные области Северного полушария; подробности ареала см. в POWO и Flora of China.',
       NULL, 'UNVERIFIED'
WHERE NOT EXISTS (
    SELECT 1 FROM plants WHERE lower(trim(scientific_name)) = lower('Bidens tripartita')
);

INSERT INTO knowledge_claims (plant_id, claim_type, title, claim_text, source_id,
                               source_locator, review_status)
SELECT p.id, 'GENERAL_INFO', 'Ботаническое описание',
       'Bidens tripartita L. — однолетнее растение высотой примерно 10–150 см. Листья супротивные, от цельных до глубоко разделённых; корзинки одиночные или по две-три. Краевые цветки обычно отсутствуют, иногда их бывает от одного до пяти; плоды — уплощённые семянки с крючковатыми остями.',
       s.id, 'Flora of China, vol. 20–21 (2011), p. 858, entry 3: Bidens tripartita',
       'PENDING'
FROM plants p
JOIN sources s ON lower(trim(s.title)) = lower('Flora of China, Volume 20–21: Bidens tripartita')
WHERE lower(trim(p.scientific_name)) = lower('Bidens tripartita')
  AND NOT EXISTS (
      SELECT 1 FROM knowledge_claims c
      WHERE c.plant_id = p.id AND c.title = 'Ботаническое описание'
  );

INSERT INTO knowledge_claims (plant_id, claim_type, title, claim_text, source_id,
                               source_locator, review_status)
SELECT p.id, 'GENERAL_INFO', 'Ареал и местообитание',
       'POWO указывает для вида умеренные области Северного полушария и однолетний жизненный цикл. В описании Flora of Iraq растение отмечено у водоёмов, ручьёв, канав и берегов рек. Эти сведения являются ботанико-экологическими, а не рекомендацией по применению.',
       s.id, 'POWO, General information; Flora of Iraq, vol. 6 (2019), Ecology and Distribution',
       'PENDING'
FROM plants p
JOIN sources s ON lower(trim(s.title)) = lower('Plants of the World Online: Bidens tripartita')
WHERE lower(trim(p.scientific_name)) = lower('Bidens tripartita')
  AND NOT EXISTS (
      SELECT 1 FROM knowledge_claims c
      WHERE c.plant_id = p.id AND c.title = 'Ареал и местообитание'
  );

INSERT INTO knowledge_claims (plant_id, claim_type, title, claim_text, source_id,
                               source_locator, review_status)
SELECT p.id, 'GENERAL_INFO', 'Что сообщает литература о традиционном применении',
       'Обзор Shikov et al. описывает традиционное применение Bidens tripartita в России при катаральном рините, ангине и ОРЗ, а также в фитотерапевтической традиции при колите, подагре и рахите у детей. Авторы отдельно отмечают недостаточность опубликованных данных об эффективности. Это пересказ традиционных практик, не подтверждение клинической пользы, не рекомендация по лечению и не указание дозировки.',
       s.id, 'Journal of Ethnopharmacology 154 (2014), pp. 487–488, section 5.1.1 (Herba Bidentis); DOI: 10.1016/j.jep.2014.04.007',
       'PENDING'
FROM plants p
JOIN sources s ON lower(trim(s.title)) = lower('Medicinal Plants of the Russian Pharmacopoeia: their history and applications')
WHERE lower(trim(p.scientific_name)) = lower('Bidens tripartita')
  AND NOT EXISTS (
      SELECT 1 FROM knowledge_claims c
      WHERE c.plant_id = p.id AND c.title = 'Что сообщает литература о традиционном применении'
  );
