package com.agent.aiagent.domain.chat.service;

import com.agent.aiagent.domain.chat.dto.ChatSearchResponse;
import com.agent.aiagent.domain.chat.repository.ChatSearchRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChatSearchService {

    private final ChatSearchRepository repository;

    public ChatSearchResponse search(String query, int page, int size) {
        return search(query, page, size, null);
    }

    public ChatSearchResponse search(String query, int page, int size, String projectId) {
        if (projectId != null && !projectId.equals("general") && projectId.length() > 36) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "프로젝트 필터가 올바르지 않습니다.");
        }
        String keyword = query == null ? "" : query.strip();

        if (keyword.length() > 200 || page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색어 또는 페이지 범위가 올바르지 않습니다.");
        }

        List<ChatSearchResponse.Hit> rows = repository.find(keyword, size + 1, (long) page * size, projectId);
        boolean hasMore = rows.size() > size;

        return new ChatSearchResponse(
                List.copyOf(rows.subList(0, Math.min(rows.size(), size))),
                page,
                size,
                hasMore
        );
    }
}
