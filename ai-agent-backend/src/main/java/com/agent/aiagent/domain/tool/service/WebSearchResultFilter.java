package com.agent.aiagent.domain.tool.service;

import com.agent.aiagent.infra.tavily.dto.TavilySearchResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Component
public class WebSearchResultFilter {

    public List<TavilySearchResult> filter(String query, List<TavilySearchResult> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }

        List<TavilySearchResult> filteredResults = new ArrayList<>();
        Set<String> urls = new HashSet<>();

        for (TavilySearchResult result : results) {
            if (result == null) {
                continue;
            }
            String key = WebSearchSources.urlKey(result.url());
            if (key == null || !urls.add(key)) {
                continue;
            }
            filteredResults.add(result);
        }

        log.info(
                "Web Search 결과 정제 완료. query={}, originalCount={}, filteredCount={}",
                query, results.size(), filteredResults.size()
        );
        return filteredResults;
    }
}
