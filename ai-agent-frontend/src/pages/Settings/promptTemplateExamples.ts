import type {PromptTemplateDraft} from "../../types/promptTemplate";

export const promptTemplateExamples: PromptTemplateDraft[] = [
    {name: "드라마 줄거리 요약", description: "등장인물과 주요 사건 중심으로 요약", category: "VIDEO", content: "첨부한 드라마를 분석하고 주요 사건과 등장인물 관계를 시간순으로 정리해줘. {{요약시간}}분 분량으로 줄거리를 요약해줘.", favorite: false},
    {name: "영상 하이라이트 추천", description: "흥미로운 구간과 추천 이유", category: "VIDEO", content: "첨부한 영상에서 하이라이트 {{개수}}개를 추천해줘. 구간의 시작과 종료 시간, 선정 이유를 알려줘.", favorite: false},
    {name: "쇼츠 생성 요청", description: "신규 쇼츠 생성", category: "VIDEO", content: "첨부한 영상에서 재밌는 장면을 골라 {{길이}}초 분량의 쇼츠 {{개수}}개를 만들어줘.", favorite: false},
    {name: "등장인물 분석", description: "인물 관계와 변화 분석", category: "VIDEO", content: "첨부한 영상에서 {{인물}}의 성격, 관계, 주요 행동과 변화 과정을 근거와 함께 분석해줘.", favorite: false},
    {name: "문서 핵심 요약", description: "첨부 문서의 핵심 정보", category: "DOCUMENT", content: "첨부한 문서의 핵심 내용과 결론을 {{출력형식}} 형식으로 정리해줘. 원문 근거와 확인이 필요한 사항도 표시해줘.", favorite: false},
    {name: "소스코드 리뷰", description: "버그 및 유지보수 관점 리뷰", category: "DEVELOPMENT", content: "첨부한 코드에서 버그, 보안 문제, 성능 및 유지보수 문제를 검토해줘. 변경이 필요한 위치와 이유, 검증 방법을 알려줘.", favorite: false},
    {name: "오류 로그 분석", description: "로그 기반 원인 및 해결책", category: "DEVELOPMENT", content: "첨부한 로그를 분석해 오류의 직접 원인과 가능한 근본 원인, 확인 순서, 해결 방법을 정리해줘.", favorite: false},
    {name: "회의록 정리", description: "결정 사항과 실행 항목 정리", category: "GENERAL", content: "첨부한 회의 내용을 핵심 안건, 결정 사항, 담당자별 실행 항목 및 기한으로 정리해줘. 확인되지 않은 사항은 명시해줘.", favorite: false},
];
