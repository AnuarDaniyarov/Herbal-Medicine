-- Point the shared Kazakhstan medicines source to the current public register.
UPDATE sources
SET url = 'https://register.ndda.kz/#/reestr'
WHERE lower(trim(title)) = lower('Государственный реестр лекарственных средств Республики Казахстан');

-- Use official manufacturer leaflets where a stable Kazakhstan-specific page is available.
INSERT INTO sources (title, authors, source_type, url)
SELECT v.title, v.publisher, 'REGULATORY_LABEL', v.url
FROM (VALUES
    ('Официальные инструкции Синупрет — Казахстан', 'Bionorica SE', 'https://www.sinupret.kz/instructions'),
    ('Официальные инструкции Канефрон — Казахстан', 'Bionorica SE', 'https://www.canephron.kz/instructions'),
    ('Инструкция Хофитол', 'Mayoly / Chophytol', 'https://chophytol.ru/instruktsiya/')
) AS v(title, publisher, url)
WHERE NOT EXISTS (SELECT 1 FROM sources s WHERE s.title = v.title AND s.url = v.url);

UPDATE preparations p
SET source_id = s.id
FROM sources s
WHERE p.name ILIKE 'Синупрет%'
  AND s.title = 'Официальные инструкции Синупрет — Казахстан'
  AND s.url = 'https://www.sinupret.kz/instructions';

UPDATE preparations p
SET source_id = s.id
FROM sources s
WHERE p.name ILIKE 'Канефрон%'
  AND s.title = 'Официальные инструкции Канефрон — Казахстан'
  AND s.url = 'https://www.canephron.kz/instructions';

UPDATE preparations p
SET source_id = s.id
FROM sources s
WHERE p.name ILIKE 'Хофитол%'
  AND s.title = 'Инструкция Хофитол'
  AND s.url = 'https://chophytol.ru/instruktsiya/';

UPDATE preparations
SET description = 'Растительный лекарственный препарат. Официальная инструкция в Казахстане указывает острые и хронические риносинуситы, сопровождающиеся образованием вязкого секрета; показания и возрастные ограничения зависят от формы выпуска.'
WHERE name ILIKE 'Синупрет%';

UPDATE preparations
SET description = 'Комбинация травы золототысячника, корня любистока и листьев розмарина. По инструкции производителя в Казахстане применяется в комплексной терапии воспалительных заболеваний мочевыводящих путей и для предупреждения образования почечных камней; конкретные ограничения зависят от формы выпуска.'
WHERE name ILIKE 'Канефрон%';

UPDATE preparations
SET description = 'Препарат на основе экстракта листьев артишока. Показания и ограничения следует сверять с инструкцией конкретной лекарственной формы; в инструкции производителя отдельно указано противопоказание при обструкции желчных путей.'
WHERE name ILIKE 'Хофитол%';

-- The previous seed used synthetic InChIKey strings and marked those structures
-- verified. Remove the placeholder identifiers and require external review.
UPDATE compounds
SET inchi_key = NULL,
    structure_status = 'UNVERIFIED'
WHERE left(inchi_key, 9) = 'InChIKey_';
