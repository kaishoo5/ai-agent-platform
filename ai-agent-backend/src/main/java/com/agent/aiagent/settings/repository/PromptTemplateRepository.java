package com.agent.aiagent.settings.repository;

import com.agent.aiagent.settings.entity.PromptTemplate;
import com.agent.aiagent.settings.entity.PromptTemplate.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PromptTemplateRepository extends JpaRepository<PromptTemplate, String> {

    @Query("""
            select t from PromptTemplate t
            where (:category is null or t.category = :category)
            and (:query = '' or locate(lower(:query), lower(t.name)) > 0
                or locate(lower(:query), lower(t.content)) > 0)
            order by t.favorite desc, t.updatedAt desc, t.id asc
            """)
    List<PromptTemplate> search(@Param("query") String query, @Param("category") Category category);
}
