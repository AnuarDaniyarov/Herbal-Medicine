package kz.iitu.medicineplatform.assistant;

import java.util.List;
import kz.iitu.medicineplatform.knowledge.KnowledgeClaimResponse;
import org.springframework.stereotype.Component;

/** Safe initial provider: quotes verified database claims and does not claim to be an LLM. */
@Component
public class SourceExtractiveAnswerGenerator implements AssistantAnswerGenerator {
    @Override
    public AssistantGeneration generate(String question, List<KnowledgeClaimResponse> evidence) {
        StringBuilder answer = new StringBuilder();
        answer.append("По вашему вопросу найдены следующие сведения в проверенной базе:\n\n");
        for (int i = 0; i < evidence.size(); i++) {
            KnowledgeClaimResponse claim = evidence.get(i);
            String subject = claim.plantName() != null ? claim.plantName() : claim.preparationName();
            String type = claim.claimType() == null ? "СВЕДЕНИЕ" : claim.claimType().name();
            answer.append(i + 1).append(". ").append(subject == null ? "Объект" : subject)
                    .append(" — ").append(type).append(". ")
                    .append(claim.title()).append(": ")
                    .append(claim.claimText()).append("\n")
                    .append("   Источник: ").append(claim.source().title());
            if (claim.sourceLocator() != null && !claim.sourceLocator().isBlank()) {
                answer.append("; локатор: ").append(claim.sourceLocator());
            }
            answer.append(".\n\n");
        }
        answer.append("Это справочная выдержка из базы данных без медицинской интерпретации. "
                + "Для решения о лечении, дозировке или совместимости обратитесь к врачу или фармацевту.");
        return new AssistantGeneration(
                answer.toString(), "SOURCE_EXTRACTIVE", false,
                evidence.stream().map(KnowledgeClaimResponse::id).toList());
    }
}
