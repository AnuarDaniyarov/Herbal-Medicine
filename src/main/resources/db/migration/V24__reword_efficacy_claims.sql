-- Removes efficacy assertions from seed claim texts (defect R2 / spec item D1.4).
--
-- V9 inserted four INDICATION claims whose wording asserts clinical efficacy
-- ("Эффективность подтверждена клиническими исследованиями", "эффективна при СРК").
-- Nobody has checked those statements, or the cited page ranges, against the printed
-- WHO monographs. Now that V23 serves source-cited claims to end users, the wording
-- must describe what the monograph documents rather than assert a proven effect.
--
-- V9 itself is left untouched: an applied migration is never edited retroactively.
-- Each UPDATE matches the exact original text, so re-running this is a no-op.

UPDATE knowledge_claims
SET claim_text = 'В монографии ВОЗ корень валерианы описан для применения при бессоннице, нервном возбуждении и стрессе. Содержит валериановую кислоту; описано седативное действие на центральную нервную систему. Степень доказанности эффекта по первоисточнику не сверялась.'
WHERE claim_text = 'Корень валерианы используется для лечения бессонницы, нервного возбуждения и стресса. Содержит валериановую кислоту, которая оказывает седативное действие на центральную нервную систему. Эффективность подтверждена клиническими исследованиями.';

UPDATE knowledge_claims
SET claim_text = 'В монографии ВОЗ указано применение мяты перечной при синдроме раздражённого кишечника. Ментол расслабляет гладкую мускулатуру ЖКТ. Степень доказанности эффекта по первоисточнику не сверялась.'
WHERE claim_text = 'Мята перечная эффективна при СРК, снижает частоту и интенсивность болей в животе. Ментол расслабляет гладкую мускулатуру ЖКТ.';

UPDATE knowledge_claims
SET claim_text = 'В монографии ВОЗ указано применение имбиря при тошноте, в том числе связанной с беременностью, химиотерапией и морской болезнью. Гингеролы и шогаолы действуют на рецепторы ЖКТ и вестибулярный аппарат. Степень доказанности эффекта по первоисточнику не сверялась.'
WHERE claim_text = 'Имбирь эффективен при тошноте, связанной с беременностью, химиотерапией, морской болезнью. Гингеролы и шогаолы действуют на рецепторы ЖКТ и вестибулярный аппарат.';

UPDATE knowledge_claims
SET claim_text = 'В монографии ВОЗ указано применение экстракта корня Pelargonium sidoides при остром бронхите: описано влияние на частоту кашля, отхождение мокроты и длительность заболевания. Степень доказанности эффекта по первоисточнику не сверялась.'
WHERE claim_text = 'Экстракт корня Pelargonium sidoides эффективен при остром бронхите. Снижает частоту кашля, улучшает отхождение мокроты и сокращает длительность заболевания.';
