-- Fill only missing botanical profile fields for an existing Bidens record.
-- Preserve any locally curated values and its current review status.
UPDATE plants
SET description = CASE
        WHEN description IS NULL OR trim(description) = ''
            THEN 'Bidens tripartita L. — однолетнее растение семейства Asteraceae. По Flora of China, обычно 10–150 см высотой; листья супротивные, цельные или глубоко разделённые, корзинки одиночные либо по две-три. Вид растёт на влажных участках и у водоёмов. Литература описывает традиционное применение травы, но это не подтверждает клиническую эффективность или безопасность. Источниковые сведения и ограничения приведены в утверждениях с библиографическими ссылками.'
        ELSE description
    END,
    name_ru = COALESCE(NULLIF(trim(name_ru), ''), 'Череда трёхраздельная'),
    family = COALESCE(NULLIF(trim(family), ''), 'Asteraceae')
WHERE lower(trim(scientific_name)) = lower('Bidens tripartita');
