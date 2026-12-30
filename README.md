# AI Agent Platform

Spring Boot 4.1.4 + React 19 기반의 개인 AI Agent 프로젝트입니다.

Ollama 또는 Gemini로 대화하고, 첨부한 문서와 영상에 관해 질문할 수 있습니다.
영상에서 하이라이트를 골라 쇼츠를 만들거나 여러 회차를 요약하고, 채팅에서 생성한 영상의 제목과 자막을 편집할 수 있습니다.

[기존 설치 환경 업데이트](#기존-설치-환경-업데이트) · [쇼츠 사용법](#쇼츠-사용법) · [개발 및 검증](#개발-및-검증)

## 기존 설치 환경 업데이트

기존 MariaDB에 `video_style_preset` 테이블이 없다면 **백엔드를 재기동하기 전에**
애플리케이션이 사용하는 DB에서 [프리셋 테이블 생성 SQL](ai-agent-backend/sql/create-video-style-preset.sql)을 실행합니다.
기본 설정이 `spring.jpa.hibernate.ddl-auto=validate`이므로 서버는 시작할 때 스키마를 검증합니다.

```sql
SELECT DATABASE();
SHOW CREATE TABLE video_style_preset;
```

이 스크립트는 프리셋 테이블만 생성합니다. 신규 설치에 필요한 전체 스키마는 포함하지 않습니다.
기존 영상과 기본 설정을 옮기거나 샘플 프리셋을 넣을 필요는 없습니다.

## Tech Stack

### Backend

-   Java 25 LTS
-   Spring Boot 4.1.4
-   Gradle Wrapper 9.9.4
-   Spring MVC / WebFlux
-   Spring Data JPA
-   MariaDB
-   Redis
-   Ollama / Gemini
-   Playwright / Chromium
-   Apache PDFBox
-   Apache POI
-   FFmpeg / Whisper

### Frontend

-   React 19
-   TypeScript
-   Vite
-   Zustand
-   React Query
-   React Router
-   React Markdown
-   remark-gfm
-   Prism Syntax Highlighter

## Architecture

``` text
React 19
   │
   │ REST / SSE
   ▼
Spring Boot 4.1.4
   │
   ├─ Chat / Conversation
   │    ├─ Multi Room
   │    ├─ Streaming
   │    ├─ Conversation Summary
   │    └─ Agent Memory
   │
   ├─ Agent
   │    ├─ Tool Calling
   │    ├─ Web Search
   │    └─ Source / Execution Step
   │
   ├─ File / RAG
   │    ├─ TXT
   │    ├─ PDF
   │    ├─ DOCX
   │    └─ XLSX
   │
   ├─ Video
   │    ├─ Whisper
   │    ├─ Frame Analysis
   │    ├─ Video Summary
   │    ├─ Shorts Generation / Style Presets
   │    └─ Video Editing / Version History
   │
   ├─ Ollama (Text / Vision / Embedding)
   └─ Gemini (Text / Vision)
```

## Features

### Chat

-   [x] React + Spring Boot 연동
-   [x] Ollama / Gemini 연동
-   [x] SSE 기반 실시간 응답 스트리밍
-   [x] 멀티 채팅방
-   [x] 활성 채팅방 복원
-   [x] 채팅방 이름 변경
-   [x] 채팅방 고정 / 고정 해제
-   [x] 채팅방 삭제
-   [x] 사용자 질문 수정 후 재생성
-   [x] 마지막 AI 답변 재생성
-   [x] 사용자 / AI 메시지 복사
-   [x] 생성 중인 채팅방 상태 관리
-   [x] 최신 메시지 이동
-   [x] 빈 채팅 Prompt Suggestion

### Markdown / Response UI

-   [x] Markdown 렌더링
-   [x] GFM 지원
-   [x] Syntax Highlighting
-   [x] 코드 블록 복사
-   [x] Markdown strong 보정
-   [x] 긴 URL / 코드 overflow 처리
-   [x] 넓은 Markdown Table 전용 가로 스크롤
-   [x] Source 표시
-   [x] Agent 실행 단계 표시

### File / RAG

-   [x] 파일 업로드
-   [x] TXT 분석
-   [x] PDF 분석
-   [x] DOCX 분석
-   [x] XLSX 분석
-   [x] RAG
-   [x] Embedding 기반 검색
-   [x] 다중 파일 첨부
-   [x] 파일 중복 선택 방지

### Agent / Tool Calling

-   [x] Tool Calling
-   [x] Tool Calling 후 최종 응답 생성
-   [x] Agent 실행 상태 UI
-   [x] 웹 검색 결과 Source 연동

영상 요청에서 `VideoRequestPolicy`는 우선 제안할 도구와 실행을 허용할 작업을 구분합니다.
`VideoToolCallGuard`는 모델이 제안한 호출을 허용 목록과 대조하고, 영상 변경 작업의 중복·혼합 호출을 차단합니다.
`VideoToolArgumentsGuard`는 생성 전에 인자 형식과 첨부 파일의 채팅방 소속, 파일 존재 여부 등을 확인합니다.

### Video

-   [x] 영상 분석
-   [x] Whisper 음성 분석
-   [x] 영상 Frame 분석
-   [x] 영상 요약 및 드라마 여러 회차 요약
-   [x] Shorts 구간 자동 선정
-   [x] Shorts 다중 생성
-   [x] SRT / ASS 자막 생성
-   [x] GIF 오버레이 및 제목·자막 스타일 적용
-   [x] 제목·자막 편집, 편집 이력 조회 및 버전 복원
-   [x] FFmpeg 자막 Burn-in
-   [x] 생성 결과 다운로드

### Conversation Memory

-   [x] 채팅방 단위 Conversation Summary
-   [x] 장기 Agent Memory
-   [x] Embedding 기반 관련 Memory 검색
-   [x] 다른 채팅방에서 Memory 재사용
-   [x] Memory 자동 ADD / UPDATE
-   [x] Settings에서 Memory ON / OFF
-   [x] Memory 목록 조회
-   [x] Memory 직접 수정
-   [x] 수정 시 Embedding 재생성
-   [x] Memory 개별 삭제
-   [x] Memory 전체 삭제

### Settings

-   [x] Backend 상태 확인
-   [x] Ollama 상태 확인
-   [x] Ollama Endpoint 표시
-   [x] 설치된 Ollama Model 조회
-   [x] Text Model 런타임 변경
-   [x] Vision Model 런타임 변경
-   [x] Embedding Model 런타임 변경
-   [x] Agent Memory 관리
-   [x] 영상 기본 폰트 및 제목·자막 스타일 설정
-   [x] 9:16 실시간 미리보기 및 드래그 위치 조절
-   [x] 스타일 프리셋 저장, 불러오기, 덮어쓰기, 이름 변경 및 삭제

## 쇼츠 사용법

### 1. 스타일 저장

**Settings → Video Configuration**에서 제목과 자막의 폰트, 크기, 색상, 테두리, 배경, 세로 위치를 조절합니다.
미리보기에서 제목이나 자막을 드래그하거나 선택한 뒤 ↑/↓로 1px, Shift + ↑/↓로 10px씩 옮길 수 있습니다.

| 1080 × 1920 기준 | Y 좌표의 기준점 | 범위 |
| --- | --- | --- |
| 제목 | 제목 영역 상단 | 0~1680px |
| 자막 | 자막 하단 | 0~1920px |

미리보기 예시 문구는 저장되지 않습니다. 브라우저와 FFmpeg의 글꼴 처리 차이로 자막 줄바꿈과 테두리가 다르게 보일 수 있습니다.

- **기본 설정 저장**은 이후 생성할 쇼츠의 기본값을 `app_setting`에 저장합니다.
- **프리셋 저장**은 현재 편집값을 이름과 함께 `video_style_preset`에 별도로 저장합니다. 예를 들어 `예능`과 `드라마`를 만들어 두고 선택할 수 있습니다.
- **프리셋 불러오기**는 화면의 편집값만 바꿉니다. 기본값으로 쓰려면 불러온 뒤 변경사항을 저장합니다.

### 2. 채팅에서 생성 및 편집

영상 첨부 없이 프리셋을 조회할 수 있습니다. 새 쇼츠를 만들 때는 원본 영상을 첨부하고,
채팅 입력창에서 프리셋을 선택하거나 메시지에 저장된 이름을 적습니다. 채팅방을 바꾸면 선택이 초기화됩니다.

| 작업 | 채팅 예시 |
| --- | --- |
| 목록 조회 | 저장된 영상 스타일 프리셋 목록 보여줘 |
| 설정 확인 | 예능 프리셋 설정값 알려줘 |
| 입력창에서 선택한 스타일 사용 | 이 영상으로 30초짜리 쇼츠 1개 만들어줘 |
| 다른 프리셋 지정 | 드라마 프리셋으로 쇼츠 2개 만들어줘 |
| 이번 요청만 기본값 사용 | 기본 설정으로 쇼츠 만들어줘 |
| 생성 후 편집 | 방금 만든 쇼츠 제목을 오늘의 주요 장면으로 변경해줘 |
| 복원 | 이전 버전으로 복원해줘 |

메시지에 명시한 프리셋이나 기본 설정이 입력창 선택보다 우선합니다.
둘 다 지정하지 않으면 Settings의 기본값을 사용합니다. 제목 또는 자막 폰트를 따로 지정하면 해당 폰트만 우선 적용합니다.
프리셋에 저장된 빈 폰트 값은 시스템 기본 폰트를 뜻합니다.

채팅에서 선택한 프리셋은 신규 쇼츠 생성에만 적용됩니다. 선택한 프리셋이 삭제됐거나 지정한 폰트가 없으면
목록을 새로고침하고 사용 가능한 항목을 선택합니다. 기존 영상 복원에는 해당 버전에 보관된 스타일과 ASS 자막 파일을 사용합니다.

## Model Configuration

현재 Text / Vision / Embedding 모델은 Settings 화면에서 변경할 수 있으며
서버 재시작 없이 런타임에 반영됩니다.

``` text
TEXT_MODEL
VISION_MODEL
EMBEDDING_MODEL
MEMORY_ENABLED
```

설정값은 MariaDB의 `app_setting` 테이블에 저장됩니다.

## Agent Memory

Agent Memory는 채팅방별 Conversation Summary와 별도로 동작하는 장기 기억
기능입니다.

``` text
User Question
    │
    ▼
Embedding
    │
    ▼
Relevant Memory Search
    │
    ▼
Conversation Context
    │
    ├─ Agent Memory
    ├─ Conversation Summary
    └─ Recent Messages
    │
    ▼
LLM Response
    │
    ▼
Memory Extraction
    │
    ├─ ADD
    ├─ UPDATE
    └─ NONE
```

Memory를 OFF하면 기존 Memory 데이터는 유지되지만 관련 Memory 검색과
새로운 Memory 자동 저장은 수행하지 않습니다.

## 개발 및 검증

[GitHub Actions CI](.github/workflows/ci.yml)는 main 대상 PR 및 main 푸시에서 프론트엔드와 백엔드를 각각 검증합니다.
아래 명령은 저장소 루트에서 시작하는 Windows PowerShell 기준입니다.

### 프론트엔드 (Node.js 24)

```powershell
cd ai-agent-frontend
npm ci
npm run lint
npm run build
npm run dev
```

Windows에서 5173 포트가 예약되어 `EACCES`가 발생하면 사용 가능한 포트를 지정합니다. 예를 들어 `npm run dev -- --port 5600`을 사용할 수 있습니다.

### 백엔드 (JDK 25 LTS)

JDK 25 (CI와 동일한 [Eclipse Temurin 25](https://adoptium.net/temurin/releases/?version=25) 권장)를 설치합니다.
Gradle Wrapper 9.9.4를 사용하므로 Gradle을 별도로 설치할 필요는 없습니다.
Wrapper는 공식 배포본의 [SHA-256 체크섬](https://gradle.org/release-checksums/)을 검증하도록 설정되어 있습니다.

#### Windows JAVA_HOME 설정

1. Windows의 **시스템 환경 변수 편집 → 환경 변수**에서 `JAVA_HOME`을 설치된 JDK 25 루트 경로로 설정합니다. 예시: `C:\Program Files\Eclipse Adoptium\jdk-25.0.x+N` (`bin` 폴더 제외).
2. `Path`에 `%JAVA_HOME%\bin`을 추가하고 이전 JDK 경로보다 앞에 배치합니다.
3. PowerShell을 새로 열고 실제 적용된 버전을 확인합니다.

```powershell
$env:JAVA_HOME
java -version
javac -version
cd ai-agent-backend
.\gradlew.bat --version
```

Java와 Gradle JVM이 모두 25인지 확인합니다.

#### IntelliJ IDEA 설정

1. **File → Project Structure → Project**에서 Project SDK를 JDK 25로 선택하고 Language level을 SDK default로 설정합니다.
2. **Settings → Build, Execution, Deployment → Build Tools → Gradle**에서 Distribution은 Wrapper, Gradle JVM은 설치한 JDK 25로 선택합니다.
3. Gradle 프로젝트를 Reload하고 기존 Java 21 실행 구성의 JRE도 JDK 25로 변경합니다.

영상 제목 렌더링에 필요한 Chromium은 Gradle 작업으로 설치할 수 있습니다.
개발 DB와 외부 서비스 설정을 준비한 뒤 `ai-agent-backend` 디렉터리에서 서버를 실행합니다.

```powershell
.\gradlew.bat installPlaywrightChromium
.\gradlew.bat bootRun
```

전체 빌드와 테스트는 별도 테스트 DB를 연결한 환경에서 실행합니다.
`clean build`에는 모든 테스트와 실행 가능한 Spring Boot JAR(`build/libs/ai-agent-backend-0.0.1-SNAPSHOT.jar`) 생성이 포함됩니다.

```powershell
.\gradlew.bat clean build
Get-ChildItem build/libs
```
CI는 일회용 MariaDB에 `create-drop`을 사용합니다. **데이터를 보존할 DB에는 이 설정을 적용하지 마세요.**

실제 모델과 렌더링을 확인하려면 짧은 영상을 첨부하고 기본 설정과 프리셋으로 각각 쇼츠를 생성합니다.
두 결과의 제목·자막을 비교한 뒤 제목을 변경하고 이전 버전으로 복원해 스타일이 유지되는지 확인합니다.

## Roadmap

-   [ ] RAG / 파일 검색 고도화
-   [ ] 대화 검색 강화
-   [ ] 웹 검색 / Source UX 고도화
