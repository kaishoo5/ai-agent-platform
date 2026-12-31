# 프로젝트 공용 파일 관리 (3차)

## DB 및 배포
PR #26 프로젝트 테이블과 PR #27 프로젝트 AI 설정 SQL이 적용된 DB에서
`ai-agent-backend/sql/create-project-shared-files.sql`을 실행한 뒤 백엔드를 재기동합니다.
기존 SQL의 utf8mb4_unicode_ci 기준이며, 자체 변경된 chat_project.ID의 문자셋/콜레이션은 FK 생성 전에 일치시켜야 합니다.
기존 chat_file, chat_file_chunk, 영상 및 대화 테이블은 변경하지 않습니다.

## 소유권과 저장
- B안: project_shared_file / project_shared_chunk 분리. 기존 ROOM_ID NOT NULL, 기존 ID와 접근 범위 보존.
- project_id FK RESTRICT, file_id FK RESTRICT. 프로젝트 삭제는 공용 파일 1개 이상이면 거절.
- 원본은 업로드 디렉터리의 project-shared/{projectId}/{fileId}.{extension}에 보관. UUID 경로, 원본 이름은 검증된 표시용 값.
- SHA-256 스트리밍 계산 및 프로젝트별 unique index를 이용하여 이름과 무관하게 중복 방지. 다른 프로젝트 간 재사용하지 않음.
- 목록은 파일 메타데이터만 조회하며 Chunk 개수는 성공한 분석 트랜잭션에서 같이 기록. Chunk 조회는 필요한 index만, 임베딩 배열 미반환.
- 업로드 및 프로젝트 삭제는 동일 프로젝트 행의 비관적 잠금과 FK로 경합 방지. 파일 분석 상태 변경은 파일 행 잠금.
- 삭제는 DELETE_PENDING 상태를 먼저 DB에 확정한 뒤 원본 제거, Chunk 제거, 메타데이터 삭제. 실패 또는 중단 시 동일 파일 삭제 재시도로 정리 가능. 프로젝트 삭제는 잔여 파일이 있는 동안 금지.
- DB 롤백 시 신규 업로드 파일을 지우는 동기화 콜백. 프로세스 강제종료 시 DB에 없는 staging/원본 파일은 자동 삭제하지 않으며 관리자가 백업 후 정리해야 함.
- 단일 백엔드 프로세스 구성에서 재시작 시 ANALYZING은 FAILED로 갱신, 이전 성공 데이터 유지, 유료 작업 자동 재실행 금지. 다중 인스턴스 작업 리스/공유 저장소는 별도 설계 필요.

## API
`/api/chat/projects/{projectId}/files`
- GET 목록, POST multipart file 단건. UI는 여러 파일을 독립 요청으로 순차 업로드하여 실패 격리.
- GET /{fileId} 상세, GET /{fileId}/download (attachment, inline=true는 PNG/JPG/JPEG/GIF/WEBP/MP4만).
- GET /{fileId}/chunks/{index} 원문과 타임스탬프 (임베딩 미포함).
- POST /{fileId}/analyze {consent:true}, DELETE /{fileId}.
- 모든 개별 조회/갱신은 projectId/fileId 조합으로 검증. 기존 방 파일 API에는 공용 파일이 존재하지 않음.

## 분석
- 업로드 기본값은 원본만 보관. 사용자 명시 동의 시 업로드 후 분석 또는 개별 분석/재시도/재분석. 자동 유료 호출 없음.
- 기존 문서/코드/ZIP extractor, 일반 및 코드 chunk splitter, EmbeddingProvider와 JSON 변환 재사용.
- MP4의 전역 Vision 설정이 Gemini이면 기존 Gemini 업로드·구간 분석 재사용. 그 외 기존 FFmpeg/Whisper/프레임 추출·중복 제거/Vision 분석·시간 기반 Chunk 병합 재사용.
- 내부 분석은 기존 전역 모델 정책, usage context 및 기존 API 비용 한도 검사 적용. 로그 ROOM_ID는 NULL(가짜 방 금지), 기존 EMBEDDING/VIDEO_ANALYSIS 목적 집계 유지.
- 기존 방 전체 영상 요약, 편집용 세그먼트 및 결과물은 생성하지 않음. 프로젝트 Chunk에 분석 원문/자막(병합)과 구간 저장.
- 재분석 결과는 완전한 분석 및 Embedding 생성 성공 뒤 한 트랜잭션으로 교체. 실패 시 마지막 성공 Chunk 유지. 기존 프로젝트/방 파일의 자동 재분석 없음.
- 지원 형식은 기존 allowlist: txt/md/java/js/ts/tsx/json/sql/xml/yaml/yml/properties/pdf/docx/xlsx/zip/png/jpg/jpeg/gif/webp/mp4/mkv. 이미지: 보관/미리보기만. 브라우저 코덱에 따라 MP4 재생 제한, MKV는 다운로드 및 분석 원문 미리보기.
- 업로드는 500MB, 영상 4GB 기존 정책 적용. 추출 및 전체 임베딩 결과 준비의 메모리 사용량은 기존 라이브러리/분석 크기에 의존하며 대용량 분석은 별도 부하 검증 필요.
- 4차 통합 RAG, 채팅 자동 첨부/검색, Source Preview 연동 및 5차 Memory 공유는 미구현.

## 로컬 확인
1. A/B 프로젝트 생성, A 공용 파일 관리에서 파일 여러 개를 업로드. 중복 내용만 차단, B의 독립 업로드 허용.
2. 기본값에서 분석 대기 상태 및 외부 모델 호출 없음. 동의 후 분석, 완료 시 Chunk 및 원문 조회, 실패 후 재시도.
3. 재분석 실패 시 기존 성공 Chunk 유지. 분석 중 삭제 차단. 원본 다운로드 후 SHA-256 비교.
4. A 공용 파일이 존재할 때 프로젝트 삭제 차단. 공용 파일 삭제 후 프로젝트 삭제 시 채팅방/첨부파일 보존.
5. A/B 사이 채팅방 이동 후 공용 파일 개수만 변경, 기존 메시지/첨부파일 유지.
6. 파일 삭제 오류 후 삭제 재시도, 분석 중 서버 재시작 시 실패 표시 및 수동 재시도.
