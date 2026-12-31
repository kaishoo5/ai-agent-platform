package com.agent.aiagent.domain.chat.repository;

import com.agent.aiagent.domain.chat.dto.ChatSearchResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class ChatSearchRepository {

    private static final String RECENT_ROOMS = """
            WITH room_activity AS (
                SELECT ROOM_ID, MAX(CREATED_AT) AS last_message_at
                FROM chat_message
                GROUP BY ROOM_ID
            )
            SELECT r.ID AS room_id, r.TITLE AS title, r.PROJECT_ID AS project_id, pr.NAME AS project_name, FALSE AS title_matched,
                   NULL AS message_id, NULL AS message_role, NULL AS preview,
                   COALESCE(a.last_message_at, r.CREATED_AT) AS last_conversation_at
            FROM chat_room r
            LEFT JOIN room_activity a ON a.ROOM_ID = r.ID
            LEFT JOIN chat_project pr ON pr.ID = r.PROJECT_ID
            WHERE (:scope = 0 OR (:scope = 1 AND r.PROJECT_ID IS NULL) OR (:scope = 2 AND r.PROJECT_ID = :project))
            ORDER BY last_conversation_at DESC, r.ID ASC
            LIMIT :limit OFFSET :offset
            """;

    private static final String SEARCH_ROOMS = """
            WITH room_activity AS (
                SELECT ROOM_ID, MAX(CREATED_AT) AS last_message_at
                FROM chat_message
                GROUP BY ROOM_ID
            ), matching_messages AS (
                SELECT m.ID, m.ROOM_ID,
                       ROW_NUMBER() OVER (PARTITION BY m.ROOM_ID ORDER BY m.CREATED_AT DESC, m.ID DESC) AS match_rank
                FROM chat_message m
                JOIN chat_room r ON r.ID = m.ROOM_ID
                WHERE LOWER(m.ROLE) IN ('user', 'assistant')
                  AND LOWER(m.CONTENT) LIKE LOWER(:pattern) ESCAPE '!'
                  AND (:scope = 0 OR (:scope = 1 AND r.PROJECT_ID IS NULL) OR (:scope = 2 AND r.PROJECT_ID = :project))
            ), page_rooms AS (
                SELECT r.ID AS room_id, r.TITLE AS title, r.PROJECT_ID AS project_id, pr.NAME AS project_name,
                       LOWER(r.TITLE) LIKE LOWER(:pattern) ESCAPE '!' AS title_matched,
                       mm.ID AS message_id,
                       COALESCE(a.last_message_at, r.CREATED_AT) AS last_conversation_at
                FROM chat_room r
                LEFT JOIN room_activity a ON a.ROOM_ID = r.ID
                LEFT JOIN matching_messages mm ON mm.ROOM_ID = r.ID AND mm.match_rank = 1
                LEFT JOIN chat_project pr ON pr.ID = r.PROJECT_ID
                WHERE (LOWER(r.TITLE) LIKE LOWER(:pattern) ESCAPE '!' OR mm.ID IS NOT NULL)
                  AND (:scope = 0 OR (:scope = 1 AND r.PROJECT_ID IS NULL) OR (:scope = 2 AND r.PROJECT_ID = :project))
                ORDER BY title_matched DESC, last_conversation_at DESC, r.ID ASC
                LIMIT :limit OFFSET :offset
            ), preview_positions AS (
                SELECT p.*, m.ROLE AS message_role,
                       GREATEST(1, LOCATE(LOWER(:keyword), LOWER(m.CONTENT)) - 60) AS preview_start
                FROM page_rooms p
                LEFT JOIN chat_message m ON m.ID = p.message_id
            )
            SELECT p.room_id, p.title, p.title_matched, p.message_id, p.message_role,
                   CASE WHEN m.ID IS NULL THEN NULL ELSE CONCAT(
                       IF(p.preview_start > 1, '…', ''),
                       SUBSTRING(m.CONTENT, p.preview_start, 320),
                       IF(CHAR_LENGTH(m.CONTENT) >= p.preview_start + 320, '…', '')
                   ) END AS preview,
                   p.last_conversation_at, p.project_id, p.project_name
            FROM preview_positions p
            LEFT JOIN chat_message m ON m.ID = p.message_id
            ORDER BY p.title_matched DESC, p.last_conversation_at DESC, p.room_id ASC
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public List<ChatSearchResponse.Hit> find(String keyword, int limit, long offset) {
        return find(keyword, limit, offset, null);
    }

    public List<ChatSearchResponse.Hit> find(String keyword, int limit, long offset, String projectId) {
        int scope = projectId == null || projectId.isBlank() ? 0 : "general".equals(projectId) ? 1 : 2;
        String sql = keyword.isEmpty() ? RECENT_ROOMS : SEARCH_ROOMS;

        return jdbc.query(
                sql,
                Map.of(
                        "keyword", keyword,
                        "pattern", "%" + escapeLike(keyword) + "%",
                        "limit", limit,
                        "offset", offset,
                        "scope", scope,
                        "project", projectId == null ? "" : projectId
                ),
                (rs, row) -> new ChatSearchResponse.Hit(
                        rs.getString("room_id"),
                        rs.getString("title"),
                        rs.getBoolean("title_matched"),
                        rs.getString("message_id"),
                        rs.getString("message_role"),
                        rs.getString("preview"),
                        rs.getObject("last_conversation_at", LocalDateTime.class),
                        rs.getString("project_id"),
                        rs.getString("project_name")
                )
        );
    }

    static String escapeLike(String keyword) {
        return keyword.replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
    }
}
