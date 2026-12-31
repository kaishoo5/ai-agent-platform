package com.agent.aiagent.domain.usage;

import com.agent.aiagent.domain.chat.entity.ChatRoom;
import com.agent.aiagent.domain.chat.repository.ChatRoomRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class UsageDashboardPersistenceTest {

    @Autowired private UsageDashboardService dashboard;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ChatRoomRepository rooms;

    @Test
    void seoulMonthBoundaryFiltersPaginationAndDeletedRoomHistoryRemain() {
        var day = LocalDate.now(UsageDashboardService.SEOUL).withDayOfMonth(1);
        var boundary = UsageDashboardService.utc(day);
        assertThat(boundary.toLocalTime()).isEqualTo(java.time.LocalTime.of(15,0));
        String model = "usage-test-" + UUID.randomUUID();
        String request = UUID.randomUUID().toString();
        String room = rooms.saveAndFlush(new ChatRoom("usage test")).getId();
        insert(model,request,room,boundary.minusSeconds(1),"SUCCESS",99L,new BigDecimal("9"));
        insert(model,request,room,boundary,"SUCCESS",10L,new BigDecimal("0.1"));
        insert(model,request,room,boundary.plusSeconds(1),"FAILED",null,null);
        for(int i=0;i<20;i++) insert(model,request,room,boundary.plusSeconds(2+i),"CANCELLED",null,null);
        rooms.deleteById(room);
        rooms.flush();
        var data = dashboard.dashboard(day,day,"GEMINI",model,"CHAT",request,0);
        assertThat(data.selected().calls()).isEqualTo(22);
        assertThat(data.selected().totalTokens()).isEqualTo(10L);
        assertThat(data.selected().knownTokens()).isEqualTo(1);
        assertThat(data.selected().estimatedCostUsd()).isEqualByComparingTo("0.1");
        assertThat(data.selected().knownCost()).isEqualTo(1);
        assertThat(data.selected().failed()).isEqualTo(1);
        assertThat(data.selected().cancelled()).isEqualTo(20);
        assertThat(data.month().calls()).isEqualTo(22);
        assertThat(data.daily()).hasSize(1);
        assertThat(data.rooms().getFirst().label()).contains("삭제된 채팅방");
        assertThat(data.history()).hasSize(20).allSatisfy(row -> {
            assertThat(row.roomId()).isEqualTo(room);
            assertThat(row.requestId()).isEqualTo(request);
        });
        assertThat(dashboard.dashboard(day,day,"GEMINI",model,"CHAT",request,1).history()).hasSize(2);
        assertThat(dashboard.dashboard(day,day,"OLLAMA",model,"CHAT",request,0).selected().calls()).isZero();
    }

    private void insert(String model,String request,String room, LocalDateTime at,String status,Long tokens,BigDecimal cost) {
        jdbc.update("""
                insert into ai_usage_log(id,request_id,room_id,provider,model,usage_type,total_tokens,
                duration_ms,estimated_cost_usd,cost_note,status,created_at) values(?,?,?,?,?,?,?,?,?,?,?,?)
                """,UUID.randomUUID().toString(),request,room,"GEMINI",model,"CHAT",tokens,100,cost,
                cost == null ? "NO_PRICE" : "STANDARD_ESTIMATE",status,at);
    }
}
