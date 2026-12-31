package com.agent.aiagent.settings.service;

import com.agent.aiagent.settings.dto.PromptTemplateRequest;
import com.agent.aiagent.settings.dto.PromptTemplateResponse;
import com.agent.aiagent.settings.entity.PromptTemplate;
import com.agent.aiagent.settings.entity.PromptTemplate.Category;
import com.agent.aiagent.settings.repository.PromptTemplateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PromptTemplateService {

    private final PromptTemplateRepository repository;

    public List<PromptTemplateResponse> list(String query, Category category) {
        String term = query == null ? "" : query.strip();
        if (term.length() > 200) {
            throw badRequest("검색어는 200자 이하여야 합니다.");
        }
        return repository.search(term, category).stream().map(this::response).toList();
    }

    public PromptTemplateResponse detail(String id) {
        return response(find(id));
    }

    @Transactional
    public PromptTemplateResponse create(PromptTemplateRequest request) {
        validate(request);
        return response(repository.save(new PromptTemplate(
                request.name().strip(), description(request), request.category(),
                request.content(), Boolean.TRUE.equals(request.favorite())
        )));
    }

    @Transactional
    public PromptTemplateResponse update(String id, PromptTemplateRequest request) {
        validate(request);
        PromptTemplate template = find(id);
        template.update(request.name().strip(), description(request), request.category(),
                request.content(), Boolean.TRUE.equals(request.favorite()));
        return response(template);
    }

    @Transactional
    public PromptTemplateResponse duplicate(String id) {
        PromptTemplate template = find(id);
        String name = template.getName();
        int limit = 100 - " (복사본)".length();
        if (name.length() > limit) {
            // Avoid cutting a surrogate pair at the limit.
            name = name.substring(0, Character.isHighSurrogate(name.charAt(limit - 1)) ? limit - 1 : limit);
        }
        return response(repository.save(new PromptTemplate(
                name + " (복사본)", template.getDescription(), template.getCategory(),
                template.getContent(), template.isFavorite()
        )));
    }

    @Transactional
    public PromptTemplateResponse favorite(String id, Boolean favorite) {
        if (favorite == null) {
            throw badRequest("즐겨찾기 값을 입력해야 합니다.");
        }
        PromptTemplate template = find(id);
        template.setFavorite(favorite);
        return response(template);
    }

    @Transactional
    public void delete(String id) {
        repository.delete(find(id));
    }

    private PromptTemplate find(String id) {
        return repository.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "템플릿을 찾을 수 없습니다."));
    }

    private void validate(PromptTemplateRequest request) {
        if (request == null || blank(request.name()) || blank(request.content()) || request.category() == null) {
            throw badRequest("이름, 카테고리, 프롬프트 본문을 입력해야 합니다.");
        }
        if (request.name().length() > 100 || description(request).length() > 500
                || request.content().length() > 12000) {
            throw badRequest("이름 100자, 설명 500자, 본문 12000자 이하로 입력해 주세요.");
        }
    }

    private boolean blank(String value) {
        return value == null || value.codePoints().allMatch(c ->
                Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0xFEFF);
    }

    private String description(PromptTemplateRequest request) {
        return request.description() == null ? "" : request.description();
    }

    private PromptTemplateResponse response(PromptTemplate t) {
        return new PromptTemplateResponse(t.getId(), t.getName(), t.getDescription(), t.getCategory(),
                t.getContent(), t.isFavorite(), t.getCreatedAt(), t.getUpdatedAt());
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
