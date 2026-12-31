package com.agent.aiagent.settings.service;

import com.agent.aiagent.settings.dto.PromptTemplateRequest;
import com.agent.aiagent.settings.entity.PromptTemplate.Category;
import com.agent.aiagent.settings.repository.PromptTemplateRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class PromptTemplatePersistenceTest {

    @Autowired
    private PromptTemplateService service;

    @Autowired
    private PromptTemplateRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void crudSearchFavoriteDuplicateAndReload() {
        String tag = UUID.randomUUID().toString();
        String content = "소스코드 {{주제}}\nHTML <script>text</script> 100%_ " + tag;
        var first = service.create(new PromptTemplateRequest("Review " + tag, "설명", Category.DEVELOPMENT, content, false));
        var second = service.create(new PromptTemplateRequest("분석 " + tag, "", Category.ANALYSIS, "본문 " + tag, true));
        entityManager.flush();
        entityManager.clear();

        assertThat(service.detail(first.id()).content()).isEqualTo(content);
        assertThat(service.list(tag.toUpperCase(), null)).extracting(t -> t.id())
                .containsExactly(second.id(), first.id());
        assertThat(service.list("100%_", Category.DEVELOPMENT)).extracting(t -> t.id()).contains(first.id());
        assertThat(service.list(tag, Category.VIDEO)).isEmpty();
        assertThat(service.list("소스코드", Category.DEVELOPMENT)).extracting(t -> t.id()).contains(first.id());
        service.favorite(second.id(), false);
        service.favorite(first.id(), true);
        entityManager.flush();
        entityManager.clear();
        assertThat(service.list(tag, null)).extracting(t -> t.id()).containsExactly(first.id(), second.id());

        var updated = service.update(first.id(), new PromptTemplateRequest("수정 " + tag, "새 설명",
                Category.DOCUMENT, "변경 {{출력형식}}\n" + tag, true));
        var copy = service.duplicate(first.id());
        entityManager.flush();
        entityManager.clear();
        assertThat(service.detail(first.id())).isEqualTo(updated);
        assertThat(copy.id()).isNotEqualTo(first.id());
        assertThat(copy.name()).endsWith(" (복사본)");
        assertThat(copy.content()).isEqualTo(updated.content());
        assertThat(copy.category()).isEqualTo(Category.DOCUMENT);
        assertThat(copy.favorite()).isTrue();
        service.delete(first.id());
        entityManager.flush();
        entityManager.clear();
        assertThat(repository.findById(first.id())).isEmpty();
        assertThat(service.detail(copy.id()).content()).isEqualTo(updated.content());
        assertThatThrownBy(() -> service.detail(first.id()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void rejectsInvalidInputWithoutWriting() {
        long count = repository.count();
        invalid(new PromptTemplateRequest("  ", "", Category.GENERAL, "body", false));
        invalid(new PromptTemplateRequest("name", "", Category.GENERAL, "\u00A0\n", false));
        invalid(new PromptTemplateRequest("name", "", null, "body", false));
        invalid(new PromptTemplateRequest("a".repeat(101), "", Category.GENERAL, "body", false));
        invalid(new PromptTemplateRequest("name", "a".repeat(501), Category.GENERAL, "body", false));
        invalid(new PromptTemplateRequest("name", "", Category.GENERAL, "a".repeat(12001), false));
        assertThat(repository.count()).isEqualTo(count);
    }

    @Test
    void missingIdAndFavoriteAreRejected() {
        String id = UUID.randomUUID().toString();
        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.favorite(id, null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private void invalid(PromptTemplateRequest req) {
        assertThatThrownBy(() -> service.create(req))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
