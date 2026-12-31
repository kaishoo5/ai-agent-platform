package com.agent.aiagent.domain.memory.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectMemoryIntentTest {
    @ParameterizedTest
    @ValueSource(strings = {
            "이 프로젝트에서는 Java 25를 사용한다고 기억해줘.",
            "앞으로 이 프로젝트 코드는 들여쓰기 4칸으로 작성해줘.",
            "프로젝트 공용 파일 개발이 완료됐다고 기억해줘.",
            "이 프로젝트의 DB는 MariaDB라는 걸 기억해줘.",
            "Java 25를 사용한다. 프로젝트 기억에 저장해줘.",
            "Java 25를 사용한다고 메모리에 저장해주세요.",
            "Remember that the backend uses Java 25."
    })
    void explicitMemoryRequestsRemainSupported(String question) {
        assertThat(ProjectMemoryIntent.fact(question)).isNotBlank();
        assertThat(ProjectMemoryIntent.explicitSave(question)).isTrue();
        assertThat(ProjectMemoryIntent.automaticFact(question)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Java 25로 확정했어. 기억하지 마",
            "Java 25로 확정했어. 저장하지 마",
            "이 내용은 기억하지 말아줘",
            "메모리에 저장하지마",
            "이번 대화는 기억 안 했으면 좋겠어",
            "Don't remember this",
            "Please don’t save this to memory.",
            "기억은 안 했으면 좋겠어. Java 25를 기억해줘",
            "Do not remember this. Java 25를 기억해줘",
            "이 파일을 저장해줘", "영상을 저장해줘", "설정을 저장해줘",
            "프리셋을 저장해줘", "결과를 저장해줘", "이 프로젝트 설정을 저장해주세요."
    })
    void refusalOrOrdinarySaveDoesNotBecomeMemory(String question) {
        assertThat(ProjectMemoryIntent.fact(question)).isNull();
        assertThat(ProjectMemoryIntent.explicitSave(question)).isFalse();
        assertThat(ProjectMemoryIntent.automaticFact(question)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"백엔드는 Java 25를 사용한다.", "프로젝트 DB는 MariaDB로 확정했다."})
    void confirmedFactsRemainEligibleForAutomaticExtraction(String question) {
        assertThat(ProjectMemoryIntent.explicitSave(question)).isFalse();
        assertThat(ProjectMemoryIntent.automaticFact(question)).isTrue();
    }
}
